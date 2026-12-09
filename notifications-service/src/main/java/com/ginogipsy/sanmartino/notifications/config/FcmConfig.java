package com.ginogipsy.sanmartino.notifications.config;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

import java.util.Optional;

/**
 * Configurazione tipizzata MicroProfile Config per l'invio di notifiche push tramite
 * Firebase Cloud Messaging (FCM).
 */
@ConfigMapping(prefix = "sanmartino.fcm")
public interface FcmConfig {

    @WithDefault("false")
    boolean enabled();

    Optional<String> credentialsPath();
}
