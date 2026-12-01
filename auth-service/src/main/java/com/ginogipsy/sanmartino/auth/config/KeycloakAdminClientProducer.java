package com.ginogipsy.sanmartino.auth.config;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Disposes;
import jakarta.enterprise.inject.Produces;
import org.keycloak.OAuth2Constants;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.KeycloakBuilder;

/**
 * Producer Jakarta CDI per il client amministrativo di Keycloak.
 *
 * <p>Grazie all'estensione {@code quarkus-keycloak-admin-rest-client}, {@link KeycloakBuilder}
 * si appoggia automaticamente allo stack HTTP di Quarkus REST Client (Eclipse Vert.x / Netty)
 * invece di RESTEasy Classic, e viene chiuso in modo pulito allo shutdown del pod tramite {@link Disposes}.
 */
@ApplicationScoped
public class KeycloakAdminClientProducer {

    @Produces
    @ApplicationScoped
    public Keycloak keycloakAdminClient(KeycloakProperties properties) {
        return KeycloakBuilder.builder()
                .serverUrl(properties.serverUrl())
                .realm(properties.realm())
                .grantType(OAuth2Constants.CLIENT_CREDENTIALS)
                .clientId(properties.clientId())
                .clientSecret(properties.clientSecret())
                .build();
    }

    public void closeKeycloakAdminClient(@Disposes Keycloak keycloak) {
        keycloak.close();
    }
}
