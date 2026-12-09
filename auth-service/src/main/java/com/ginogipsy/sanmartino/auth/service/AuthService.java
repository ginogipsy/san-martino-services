package com.ginogipsy.sanmartino.auth.service;

import com.ginogipsy.sanmartino.auth.api.generated.model.TokenResponse;
import com.ginogipsy.sanmartino.auth.client.KeycloakOidcTokenClient;
import com.ginogipsy.sanmartino.auth.config.KeycloakProperties;
import com.ginogipsy.sanmartino.auth.exception.InvalidCredentialsException;
import com.ginogipsy.sanmartino.observability.Logged;
import com.ginogipsy.sanmartino.observability.Masked;
import com.ginogipsy.sanmartino.observability.audit.Auditable;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.WebApplicationException;
import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.keycloak.OAuth2Constants;
import org.keycloak.admin.client.Keycloak;

/**
 * Anti-Corruption Layer su Quarkus CDI ({@code ArC}) per emissione, rinnovo e revoca sessioni OIDC.
 *
 * <p>Usa il client dichiarativo {@link KeycloakOidcTokenClient} per il flusso token OIDC e
 * il client amministrativo {@link Keycloak} esclusivamente per l'invalidazione globale delle sessioni.
 */
@Logged
@ApplicationScoped
public class AuthService {

    private final Keycloak keycloak;
    private final KeycloakOidcTokenClient oidcTokenClient;
    private final KeycloakProperties properties;

    @Inject
    public AuthService(
            Keycloak keycloak,
            @RestClient KeycloakOidcTokenClient oidcTokenClient,
            KeycloakProperties properties
    ) {
        this.keycloak = keycloak;
        this.oidcTokenClient = oidcTokenClient;
        this.properties = properties;
    }

    private static TokenResponse ensureValidTokenResponse(TokenResponse token, String fallbackMessage) {
        if (token == null || token.getAccessToken() == null || token.getAccessToken().isBlank()) {
            throw new InvalidCredentialsException(fallbackMessage);
        }
        if (token.getTokenType() == null || token.getTokenType().isBlank()) {
            token.setTokenType("Bearer");
        }
        return token;
    }

    @Masked
    public TokenResponse login(String username, @Masked String password) {
        try {
            TokenResponse token = oidcTokenClient.exchangePassword(
                    properties.realm(),
                    OAuth2Constants.PASSWORD,
                    properties.clientId(),
                    properties.clientSecret(),
                    username,
                    password
            );
            return ensureValidTokenResponse(token, "Impossibile effettuare l'accesso. Verifica username e password.");
        } catch (WebApplicationException ex) {
            int status = ex.getResponse() != null ? ex.getResponse().getStatus() : 401;
            if (status == 400 || status == 401) {
                throw new InvalidCredentialsException("Username o password non corretti", ex);
            }
            throw new InvalidCredentialsException(
                    "Impossibile effettuare l'accesso. Verifica username e password.", ex);
        } catch (InvalidCredentialsException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new InvalidCredentialsException(
                    "Impossibile effettuare l'accesso. Verifica username e password.", ex);
        }
    }

    @Masked
    public TokenResponse refreshToken(@Masked String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            throw new IllegalArgumentException("Refresh token obbligatorio");
        }
        try {
            TokenResponse token = oidcTokenClient.refreshToken(
                    properties.realm(),
                    OAuth2Constants.REFRESH_TOKEN,
                    properties.clientId(),
                    properties.clientSecret(),
                    refreshToken
            );
            return ensureValidTokenResponse(token, "Refresh token non valido o scaduto");
        } catch (InvalidCredentialsException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new InvalidCredentialsException("Refresh token non valido o scaduto", ex);
        }
    }

    @Auditable(
            action = "AUTH:LOGOUT",
            resourceId = "#userId",
            description = "'Revoca sessioni OIDC per utente ' + #userId"
    )
    public void logoutUser(String userId) {
        if (userId == null || userId.isBlank()) {
            throw new InvalidCredentialsException("Utente non autenticato");
        }
        keycloak.realm(properties.realm()).users().get(userId).logout();
    }
}
