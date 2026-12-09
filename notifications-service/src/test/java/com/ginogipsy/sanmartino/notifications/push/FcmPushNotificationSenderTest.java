package com.ginogipsy.sanmartino.notifications.push;

import com.ginogipsy.sanmartino.notifications.push.PushNotificationSender.PushMessage;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.FirebaseMessagingException;
import com.google.firebase.messaging.Message;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class FcmPushNotificationSenderTest {

    @Test
    void sendToTopic_delegatesToFirebaseMessaging() throws Exception {
        FirebaseMessaging firebaseMessaging = mock(FirebaseMessaging.class);
        when(firebaseMessaging.send(any(Message.class))).thenReturn("projects/san-martino/messages/42");

        FcmPushNotificationSender sender = new FcmPushNotificationSender(firebaseMessaging);
        sender.sendToTopic("all-users", new PushMessage("Titolo", "Corpo", Map.of("type", "new-edition")));

        verify(firebaseMessaging).send(any(Message.class));
    }

    @Test
    void sendToTopic_whenFirebaseFails_rethrowsExceptionForObservabilityAndDlq() throws Exception {
        FirebaseMessaging firebaseMessaging = mock(FirebaseMessaging.class);
        FirebaseMessagingException fcmError = mock(FirebaseMessagingException.class);
        when(firebaseMessaging.send(any(Message.class))).thenThrow(fcmError);

        FcmPushNotificationSender sender = new FcmPushNotificationSender(firebaseMessaging);

        assertThatThrownBy(() -> sender.sendToTopic("all-users", new PushMessage("Titolo", "Corpo")))
                .isInstanceOf(IllegalStateException.class)
                .hasCause(fcmError);
    }
}
