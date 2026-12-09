package com.ginogipsy.sanmartino.auth.service;

import com.ginogipsy.sanmartino.auth.api.generated.model.UserLookupItem;
import com.ginogipsy.sanmartino.auth.config.KeycloakProperties;
import com.ginogipsy.sanmartino.auth.exception.UserConflictException;
import com.ginogipsy.sanmartino.observability.Logged;
import com.ginogipsy.sanmartino.observability.Masked;
import com.ginogipsy.sanmartino.observability.audit.Auditable;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.core.Response;
import org.jboss.logging.Logger;
import org.keycloak.admin.client.CreatedResponseUtil;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.representations.idm.CredentialRepresentation;
import org.keycloak.representations.idm.RoleRepresentation;
import org.keycloak.representations.idm.UserRepresentation;

import java.util.Collections;
import java.util.List;

/**
 * Anti-Corruption Layer su Quarkus CDI ({@code ArC}) per registrazione visitatori e ricerca utenti.
 *
 * <p>Isola completamente {@link UserRepresentation} all'interno del boundary del servizio,
 * esponendo solo i modelli generati dal contratto OpenAPI ({@link UserLookupItem}).
 */
@Logged
@ApplicationScoped
public class UserService {

    private static final Logger LOG = Logger.getLogger(UserService.class);

    private final Keycloak keycloak;
    private final KeycloakProperties properties;

    @Inject
    public UserService(Keycloak keycloak, KeycloakProperties properties) {
        this.keycloak = keycloak;
        this.properties = properties;
    }

    private static UserLookupItem toLookupItem(UserRepresentation u) {
        String first = u.getFirstName() != null ? u.getFirstName().trim() : "";
        String last = u.getLastName() != null ? u.getLastName().trim() : "";
        String fullName = (first + " " + last).trim();
        String email = u.getEmail() != null ? u.getEmail() : "";
        String displayName = fullName.isEmpty() ? u.getUsername() : fullName;
        return new UserLookupItem()
                .username(u.getUsername())
                .email(email)
                .displayName(displayName);
    }

    private static CredentialRepresentation createPasswordCredentials(String password) {
        CredentialRepresentation credentials = new CredentialRepresentation();
        credentials.setTemporary(false);
        credentials.setType(CredentialRepresentation.PASSWORD);
        credentials.setValue(password);
        return credentials;
    }

    public List<UserLookupItem> lookupUsers(String search, int maxResults) {
        int safeLimit = Math.clamp(maxResults, 1, 50);
        String query = (search == null || search.isBlank()) ? null : search.trim();
        try {
            return keycloak.realm(properties.realm())
                    .users()
                    .search(query, 0, safeLimit)
                    .stream()
                    .filter(u -> u.getUsername() != null && !u.getUsername().startsWith("service-account-"))
                    .map(UserService::toLookupItem)
                    .toList();
        } catch (Exception ex) {
            LOG.warnf("Impossibile interrogare Keycloak per lookup utenti (query='%s'): %s", query, ex.getMessage());
            return List.of();
        }
    }

    @Auditable(
            action = "AUTH:REGISTER",
            resourceId = "#username",
            description = "'Registrazione nuovo utente: ' + #username + ' (' + #email + ')'"
    )
    public void registerUser(
            String username,
            String email,
            @Masked String password,
            String firstName,
            String lastName
    ) {
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("Username obbligatorio");
        }
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Email obbligatoria");
        }
        if (password == null || password.length() < 6) {
            throw new IllegalArgumentException("La password deve contenere almeno 6 caratteri");
        }

        String cleanUsername = username.trim();
        UserRepresentation user = new UserRepresentation();
        user.setEnabled(true);
        user.setUsername(cleanUsername);
        user.setEmail(email.trim());
        user.setEmailVerified(true);
        user.setFirstName(firstName != null && !firstName.isBlank() ? firstName.trim() : cleanUsername);
        user.setLastName(lastName != null && !lastName.isBlank() ? lastName.trim() : cleanUsername);
        user.setRequiredActions(Collections.emptyList());
        user.setCredentials(List.of(createPasswordCredentials(password)));

        try (Response response = keycloak.realm(properties.realm()).users().create(user)) {
            int status = response.getStatus();
            switch (status) {
                case 201 -> {
                    String userId = CreatedResponseUtil.getCreatedId(response);
                    assignDefaultUserRoleBestEffort(userId);
                }
                case 409 -> throw new UserConflictException("Username o email già registrati");
                case 400 ->
                        throw new IllegalArgumentException("Dati di registrazione non validi: controlla email e password");
                case 401, 403 ->
                        throw new IllegalStateException("Servizio di registrazione temporaneamente non autorizzato (permessi Keycloak mancanti)");
                default ->
                        throw new IllegalStateException("Impossibile completare la registrazione in questo momento. Riprova più tardi.");

            }
        }
    }

    private void assignDefaultUserRoleBestEffort(String userId) {
        try {
            String realm = properties.realm();
            RoleRepresentation role = keycloak.realm(realm)
                    .roles()
                    .get("USER")
                    .toRepresentation();
            keycloak.realm(realm)
                    .users()
                    .get(userId)
                    .roles()
                    .realmLevel()
                    .add(List.of(role));
        } catch (Exception ex) {
            LOG.debugf("Ruolo predefinito USER non assegnato su realm '%s': %s", properties.realm(), ex.getMessage());
        }
    }
}
