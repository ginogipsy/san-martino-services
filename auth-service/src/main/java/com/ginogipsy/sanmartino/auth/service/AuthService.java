package com.ginogipsy.sanmartino.auth.service;

import com.ginogipsy.sanmartino.auth.api.generated.model.TokenResponse;
import com.ginogipsy.sanmartino.auth.exception.InvalidCredentialsException;
import jakarta.ws.rs.NotAuthorizedException;
import org.keycloak.OAuth2Constants;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.KeycloakBuilder;
import org.keycloak.representations.AccessTokenResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Anti-Corruption Layer verso il provider OIDC (Keycloak) per emissione, rinnovo e revoca token.
 *
 * <p>Nessun tipo specifico di Keycloak fuoriesce da questo servizio: i controller ricevono solo il
 * modello generato dal contratto OpenAPI ({@link TokenResponse}), semplificando la futura
 * migrazione interna del servizio a Quarkus 3.40 LTS.
 */
@Service
public class AuthService {

    private final Keycloak keycloak;
    private final RestClient restClient;
    private final String serverUrl;
    private final String realm;
    private final String clientId;
    private final String clientSecret;
    private final String issuerUri;

    @Autowired
    public AuthService(
            Keycloak keycloak,
            RestClient.Builder restClientBuilder,
            @Value("${keycloak.server-url}") String serverUrl,
            @Value("${keycloak.realm}") String realm,
            @Value("${keycloak.client-id}") String clientId,
            @Value("${keycloak.client-secret}") String clientSecret,
            @Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri}") String issuerUri
    ) {
        this(keycloak, restClientBuilder.build(), serverUrl, realm, clientId, clientSecret, issuerUri);
    }

    AuthService(
            Keycloak keycloak,
            RestClient restClient,
            String serverUrl,
            String realm,
            String clientId,
            String clientSecret,
            String issuerUri
    ) {
        this.keycloak = keycloak;
        this.restClient = restClient;
        this.serverUrl = serverUrl;
        this.realm = realm;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.issuerUri = issuerUri;
    }

    public TokenResponse login(String username, String password) {
        try (Keycloak userSessionClient = createPasswordGrantClient(username, password)) {
            AccessTokenResponse token = userSessionClient.tokenManager().getAccessToken();
            return new TokenResponse(
                    token.getToken(),
                    token.getTokenType() != null ? token.getTokenType() : "Bearer"
            )
                    .refreshToken(token.getRefreshToken())
                    .expiresIn(token.getExpiresIn());
        } catch (NotAuthorizedException ex) {
            throw new InvalidCredentialsException("Username o password non corretti", ex);
        } catch (Exception ex) {
            throw new InvalidCredentialsException("Impossibile effettuare l'accesso. Verifica username e password.", ex);
        }
    }

    public TokenResponse refreshToken(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            throw new IllegalArgumentException("Refresh token obbligatorio");
        }

        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "refresh_token");
        form.add("client_id", clientId);
        form.add("client_secret", clientSecret);
        form.add("refresh_token", refreshToken);

        try {
            TokenResponse response = restClient.post()
                    .uri(issuerUri + "/protocol/openid-connect/token")
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(TokenResponse.class);
            if (response == null || response.getAccessToken() == null) {
                throw new InvalidCredentialsException("Risposta token non valida dal provider OIDC");
            }
            return response;
        } catch (RestClientException ex) {
            throw new InvalidCredentialsException("Refresh token non valido o scaduto", ex);
        }
    }

    public void logoutUser(String userId) {
        if (userId == null || userId.isBlank()) {
            throw new InvalidCredentialsException("Utente non autenticato");
        }
        keycloak.realm(realm).users().get(userId).logout();
    }

    Keycloak createPasswordGrantClient(String username, String password) {
        return KeycloakBuilder.builder()
                .serverUrl(serverUrl)
                .realm(realm)
                .grantType(OAuth2Constants.PASSWORD)
                .clientId(clientId)
                .clientSecret(clientSecret)
                .username(username)
                .password(password)
                .build();
    }
}
