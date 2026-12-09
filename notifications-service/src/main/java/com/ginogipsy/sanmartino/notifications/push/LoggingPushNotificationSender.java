package com.ginogipsy.sanmartino.notifications.push;

import com.ginogipsy.sanmartino.observability.Logged;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Typed;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Implementazione stub di default: registra la notifica push sul log strutturato ECS anziche'
 * contattare Firebase Cloud Messaging. Attiva quando {@code sanmartino.fcm.enabled=false}.
 */
@Logged
@ApplicationScoped
@Typed(LoggingPushNotificationSender.class)
public class LoggingPushNotificationSender implements PushNotificationSender {

    private static final Logger LOG = LoggerFactory.getLogger(LoggingPushNotificationSender.class);

    @Override
    public void sendToTopic(String topic, PushMessage message) {
        LOG.info("[PUSH STUB] topic={} title=\"{}\" body=\"{}\" data={}",
                topic, message.title(), message.body(), message.data());
    }
}
