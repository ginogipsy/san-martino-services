package com.ginogipsy.sanmartino.notifications.push;

import java.util.Map;

public interface PushNotificationSender {

    /**
     * Invia una notifica push a un topic FCM (es. {@code "all-users"}, {@code "stand-owners"}).
     */
    void sendToTopic(String topic, PushMessage message);

    record PushMessage(String title, String body, Map<String, String> data) {

        public PushMessage {
            data = data != null ? Map.copyOf(data) : Map.of();
        }

        public PushMessage(String title, String body) {
            this(title, body, Map.of());
        }
    }
}
