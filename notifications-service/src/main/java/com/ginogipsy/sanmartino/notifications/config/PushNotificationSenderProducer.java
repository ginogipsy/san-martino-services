package com.ginogipsy.sanmartino.notifications.config;

import com.ginogipsy.sanmartino.notifications.push.FcmPushNotificationSender;
import com.ginogipsy.sanmartino.notifications.push.LoggingPushNotificationSender;
import com.ginogipsy.sanmartino.notifications.push.PushNotificationSender;
import io.quarkus.arc.DefaultBean;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.inject.Produces;

/**
 * Seleziona a runtime l'implementazione di {@link PushNotificationSender} in base a
 * {@code sanmartino.fcm.enabled} (sovrascrivibile via Vault o env var Kubernetes senza
 * ricompilare l'immagine OCI), preservando il proxy CDI {@code @Logged} su entrambi i bean.
 */
@ApplicationScoped
public class PushNotificationSenderProducer {

    @Produces
    @DefaultBean
    public PushNotificationSender pushNotificationSender(
            FcmConfig fcmConfig,
            LoggingPushNotificationSender loggingSender,
            Instance<FcmPushNotificationSender> fcmSender
    ) {
        return fcmConfig.enabled() ? fcmSender.get() : loggingSender;
    }
}
