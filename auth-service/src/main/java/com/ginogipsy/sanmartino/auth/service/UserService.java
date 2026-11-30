package com.ginogipsy.sanmartino.auth.service;

import com.ginogipsy.sanmartino.auth.api.generated.model.UserLookupItem;
import com.ginogipsy.sanmartino.auth.exception.UserConflictException;
import jakarta.ws.rs.core.Response;
import org.keycloak.admin.client.CreatedResponseUtil;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.representations.idm.CredentialRepresentation;
import org.keycloak.representations.idm.RoleRepresentation;
import org.keycloak.representations.idm.UserRepresentation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;

/**
 * Anti-Corruption Layer per la registrazione visitatori e la ricerca utenti su Keycloak.
 *
 * <p>Isola completamente {@link UserRepresentation} all'interno del boundary del servizio: verso
 * l'esterno vengono esposti esclusivamente DTO contrattualizzati in OpenAPI ({@link UserLookupItem}).
 */
@Service
public class UserService {

    private static final Logger log = LoggerFactory.getLogger(UserService.class);

    private final Keycloak keycloak;
    private final String realm;

    public UserService(
            Keycloak keycloak,
            @Value("${keycloak.realm}") String realm
    ) {
        this.keycloak = keycloak;
        this.realm = realm;
    }

    private static UserLookupItem toLookupItem(UserRepresentation u) {
        String first = u.getFirstName() != null ? u.getFirstName().trim() : "";
        String last = u.getLastName() != null ? u.getLastName().trim() : "";
        String fullName = (first + " " + last).trim();
        String email = u.getEmail() != null ? u.getEmail() : "";
        String displayName = !fullName.isEmpty() ? fullName : u.getUsername();
        return new UserLookupItem(u.getUsername(), email, displayName);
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
            return keycloak.realm(realm)
                    .users()
                    .search(query, 0, safeLimit)
                    .stream()
                    .filter(u -> u.getUsername() != null && !u.getUsername().startsWith("service-account-"))
                    .map(UserService::toLookupItem)
                    .toList();
        } catch (Exception ex) {
            log.warn("Impossibile interrogare Keycloak per lookup utenti (query='{}'): {}", query, ex.getMessage());
            return List.of();
        }
    }

    public void registerUser(
            String username,
            String email,
            String password,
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

        try (Response response = keycloak.realm(realm).users().create(user)) {
            int status = response.getStatus();
            if (status == 201) {
                String userId = CreatedResponseUtil.getCreatedId(response);
                assignDefaultUserRoleBestEffort(userId);
            } else if (status == 409) {
                throw new UserConflictException("Username o email già registrati");
            } else if (status == 400) {
                throw new IllegalArgumentException("Dati di registrazione non validi: controlla email e password");
            } else if (status == 401 || status == 403) {
                throw new IllegalStateException(
                        "Servizio di registrazione temporaneamente non autorizzato (permessi Keycloak mancanti)");
            } else {
                throw new IllegalStateException(
                        "Impossibile completare la registrazione in questo momento. Riprova più tardi.");
            }
        }
    }

    private void assignDefaultUserRoleBestEffort(String userId) {
        try {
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
            log.debug("Ruolo predefinito USER non assegnato su realm '{}': {}", realm, ex.getMessage());
        }
    }
}
