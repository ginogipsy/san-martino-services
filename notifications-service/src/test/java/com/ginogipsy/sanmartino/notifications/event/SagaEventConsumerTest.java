package com.ginogipsy.sanmartino.notifications.event;

import com.ginogipsy.sanmartino.notifications.push.PushNotificationSender;
import com.ginogipsy.sanmartino.notifications.push.PushNotificationSender.PushMessage;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.kafka.InjectKafkaCompanion;
import io.quarkus.test.kafka.KafkaCompanionResource;
import io.smallrye.reactive.messaging.kafka.companion.ConsumerTask;
import io.smallrye.reactive.messaging.kafka.companion.KafkaCompanion;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;

@QuarkusTest
@QuarkusTestResource(KafkaCompanionResource.class)
class SagaEventConsumerTest {

    private static final String SAGA_TOPIC = "sanmartino.saga.events";
    private static final String SAGA_DLQ_TOPIC = "sanmartino.saga.events.dlq";

    @InjectKafkaCompanion
    KafkaCompanion companion;

    @Inject
    RecordingPushNotificationSender recordingSender;

    @BeforeEach
    void setUp() {
        recordingSender.clear();
    }

    @Test
    void completedCreateEventWithStandsSaga_sendsPushOnVirtualThreadWithCorrelationId() {
        UUID sagaId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        String correlationId = "corr-saga-quarkus-001";
        String json = """
                {
                  "schemaVersion": "1.0",
                  "sagaId": "%s",
                  "sagaType": "CreateEventWithStands",
                  "status": "COMPLETED",
                  "eventId": "%s",
                  "standIds": ["%s"],
                  "occurredAt": "2026-11-11T18:00:00Z"
                }
                """.formatted(sagaId, eventId, UUID.randomUUID());

        ProducerRecord<String, String> record = new ProducerRecord<>(SAGA_TOPIC, sagaId.toString(), json);
        record.headers().add("X-Correlation-Id", correlationId.getBytes(StandardCharsets.UTF_8));
        companion.produceStrings().fromRecords(record).awaitCompletion();

        Awaitility.await()
                .atMost(Duration.ofSeconds(15))
                .untilAsserted(() -> assertThat(recordingSender.invocations()).hasSize(1));

        RecordedPush push = recordingSender.invocations().getFirst();
        assertThat(push.topic()).isEqualTo("all-users");
        assertThat(push.message().title()).isEqualTo("Nuova edizione di San Martino!");
        assertThat(push.message().data())
                .containsEntry("eventId", eventId.toString())
                .containsEntry("type", "new-edition");
        assertThat(push.correlationId()).isEqualTo(correlationId);
        assertThat(push.virtualThread()).isTrue();
    }

    @Test
    void compensatedSaga_doesNotSendPushAndSubsequentCompletedStillWorks() {
        UUID compensatedSagaId = UUID.randomUUID();
        UUID completedSagaId = UUID.randomUUID();
        UUID completedEventId = UUID.randomUUID();

        String compensatedJson = """
                {
                  "schemaVersion": "1.0",
                  "sagaId": "%s",
                  "sagaType": "CreateEventWithStands",
                  "status": "COMPENSATED",
                  "eventId": "%s",
                  "standIds": [],
                  "message": "Stand creation failed",
                  "occurredAt": "2026-11-11T18:05:00Z"
                }
                """.formatted(compensatedSagaId, UUID.randomUUID());

        String completedJson = """
                {
                  "schemaVersion": "1.0",
                  "sagaId": "%s",
                  "sagaType": "CreateEventWithStands",
                  "status": "COMPLETED",
                  "eventId": "%s",
                  "standIds": [],
                  "occurredAt": "2026-11-11T18:06:00Z"
                }
                """.formatted(completedSagaId, completedEventId);

        companion.produceStrings().fromRecords(
                new ProducerRecord<>(SAGA_TOPIC, "same-key", compensatedJson),
                new ProducerRecord<>(SAGA_TOPIC, "same-key", completedJson)
        ).awaitCompletion();

        Awaitility.await()
                .atMost(Duration.ofSeconds(15))
                .untilAsserted(() -> assertThat(recordingSender.invocations()).hasSize(1));

        assertThat(recordingSender.invocations().getFirst().message().data())
                .containsEntry("eventId", completedEventId.toString());
    }

    @Test
    void malformedJsonPoisonPill_isRoutedToDeadLetterQueueWithoutBlockingPartition() {
        String poisonPill = "{corrupted-json-payload";
        UUID validEventId = UUID.randomUUID();
        String validAfterPoisonJson = """
                {
                  "schemaVersion": "1.0",
                  "sagaId": "%s",
                  "sagaType": "CreateEventWithStands",
                  "status": "COMPLETED",
                  "eventId": "%s",
                  "standIds": [],
                  "occurredAt": "2026-11-11T18:10:00Z"
                }
                """.formatted(UUID.randomUUID(), validEventId);

        ConsumerTask<String, String> dlqRecords = companion.consumeStrings().fromTopics(SAGA_DLQ_TOPIC, 1);

        companion.produceStrings().fromRecords(
                new ProducerRecord<>(SAGA_TOPIC, "poison-key", poisonPill),
                new ProducerRecord<>(SAGA_TOPIC, "poison-key", validAfterPoisonJson)
        ).awaitCompletion();

        dlqRecords.awaitCompletion(Duration.ofSeconds(15));
        ConsumerRecord<String, String> dlqRecord = dlqRecords.getFirstRecord();
        assertThat(dlqRecord.value()).isEqualTo(poisonPill);
        assertThat(dlqRecord.headers().lastHeader("dead-letter-reason")).isNotNull();

        Awaitility.await()
                .atMost(Duration.ofSeconds(15))
                .untilAsserted(() -> assertThat(recordingSender.invocations())
                        .extracting(inv -> inv.message().data().get("eventId"))
                        .contains(validEventId.toString()));
    }

    @Test
    void healthAndPrometheusMetricsEndpoints_areUp() {
        given()
                .when()
                .get("/q/health/live")
                .then()
                .statusCode(200)
                .body("status", equalTo("UP"));

        given()
                .when()
                .get("/q/health/ready")
                .then()
                .statusCode(200)
                .body("status", equalTo("UP"));

        given()
                .when()
                .get("/q/metrics")
                .then()
                .statusCode(200)
                .body(containsString("application=\"notifications-service\""));
    }

    record RecordedPush(String topic, PushMessage message, String correlationId, boolean virtualThread) {
    }

    @ApplicationScoped
    static class RecordingPushNotificationSender implements PushNotificationSender {

        private final List<RecordedPush> recorded = new CopyOnWriteArrayList<>();

        @Override
        public void sendToTopic(String topic, PushMessage message) {
            recorded.add(new RecordedPush(
                    topic,
                    message,
                    MDC.get("correlationId"),
                    Thread.currentThread().isVirtual()
            ));
        }

        List<RecordedPush> invocations() {
            return List.copyOf(recorded);
        }

        void clear() {
            recorded.clear();
        }
    }
}
