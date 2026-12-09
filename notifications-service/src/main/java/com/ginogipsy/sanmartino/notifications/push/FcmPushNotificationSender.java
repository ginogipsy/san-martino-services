package com.ginogipsy.sanmartino.notifications.push;

import com.ginogipsy.sanmartino.notifications.config.FcmConfig;
import com.ginogipsy.sanmartino.observability.Logged;
import com.google.auth.oauth2.GoogleCredentials;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.FirebaseMessagingException;
import com.google.firebase.messaging.Message;
import com.google.firebase.messaging.Notification;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Typed;
import jakarta.inject.Inject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Implementazione reale su Firebase Cloud Messaging (FCM), istanziata a runtime tramite CDI
 * esclusivamente quando {@code sanmartino.fcm.enabled=true}.
 *
 * <p>A differenza della versione Spring legacy (che inghiottiva {@link FirebaseMessagingException}
 * mascherando il fallimento sia a {@code @Logged} sia al broker), rilancia l'errore in modo che
 * l'interceptor CDI registri {@code outcome=ERROR} e SmallRye Reactive Messaging instradi
 * l'evento nella Dead-Letter Queue ({@code sanmartino.saga.events.dlq}).
 */
@Logged
@ApplicationScoped
@Typed(FcmPushNotificationSender.class)
public class FcmPushNotificationSender implements PushNotificationSender {

    private static final Logger LOG = LoggerFactory.getLogger(FcmPushNotificationSender.class);

    private FcmConfig fcmConfig;
    private FirebaseMessaging messaging;

    FcmPushNotificationSender() {
        // Costruttore package-private richiesto dai client proxy ArC @ApplicationScoped
    }

    @Inject
    public FcmPushNotificationSender(FcmConfig fcmConfig) {
        this.fcmConfig = fcmConfig;
    }

    FcmPushNotificationSender(FirebaseMessaging messaging) {
        this.messaging = messaging;
    }

    @PostConstruct
    void init() {
        if (this.messaging != null) {
            return;
        }
        String credentialsPath = fcmConfig.credentialsPath()
                .filter(path -> !path.isBlank())
                .orElseThrow(() -> new IllegalStateException(
                        "sanmartino.fcm.credentials-path obbligatorio quando sanmartino.fcm.enabled=true"));

        try (InputStream credentialsStream = Files.newInputStream(Path.of(credentialsPath))) {
            FirebaseOptions options = FirebaseOptions.builder()
                    .setCredentials(GoogleCredentials.fromStream(credentialsStream))
                    .build();
            FirebaseApp app = FirebaseApp.getApps().isEmpty()
                    ? FirebaseApp.initializeApp(options)
                    : FirebaseApp.getInstance();
            this.messaging = FirebaseMessaging.getInstance(app);
        } catch (IOException ex) {
            throw new UncheckedIOException("Impossibile caricare le credenziali FCM da " + credentialsPath, ex);
        }
    }

    @Override
    public void sendToTopic(String topic, PushMessage message) {
        Message fcmMessage = Message.builder()
                .setTopic(topic)
                .setNotification(Notification.builder()
                        .setTitle(message.title())
                        .setBody(message.body())
                        .build())
                .putAllData(message.data())
                .build();

        try {
            String messageId = messaging.send(fcmMessage);
            LOG.info("FCM push sent to topic '{}' (messageId={})", topic, messageId);
        } catch (FirebaseMessagingException ex) {
            throw new IllegalStateException(
                    "FCM push to topic '" + topic + "' failed (errorCode=" + ex.getMessagingErrorCode() + ")",
                    ex
            );
        }
    }
}
