package com.ginogipsy.sanmartino.auth.config;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

/**
 * Configurazione fortemente tipizzata del realm Keycloak (SmallRye Config).
 *
 * <p>Sostituisce i singoli {@code @Value} di Spring con un mapping validato all'avvio del processo
 * e popolato automaticamente da variabili d'ambiente o dal secret KV {@code secret/auth-service}
 * in HashiCorp Vault tramite {@code quarkus-vault}.
 */
@ConfigMapping(prefix = "keycloak")
public interface KeycloakProperties {

    String serverUrl();

    String realm();

    String clientId();

    @WithDefault("public-client")
    String clientSecret();
}
