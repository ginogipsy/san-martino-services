package com.ginogipsy.sanmartino.audit.api;

import com.ginogipsy.sanmartino.audit.repository.AuditLogRepository;
import com.ginogipsy.sanmartino.observability.security.KeycloakRoleAugmentor;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.kafka.InjectKafkaCompanion;
import io.quarkus.test.kafka.KafkaCompanionResource;
import io.quarkus.test.security.TestSecurity;
import io.smallrye.reactive.messaging.kafka.companion.ConsumerTask;
import io.smallrye.reactive.messaging.kafka.companion.KafkaCompanion;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;

@QuarkusTest
@QuarkusTestResource(KafkaCompanionResource.class)
class AuditServiceIntegrationTest {

    private static final String AUDIT_TOPIC = "sanmartino.audit.events";
    private static final String AUDIT_DLQ_TOPIC = "sanmartino.audit.events.dlq";
    private static final String CORRELATION_HEADER = "X-Correlation-Id";

    @InjectKafkaCompanion
    KafkaCompanion companion;

    @Inject
    AuditLogRepository repository;

    @BeforeEach
    @Transactional
    void cleanDatabase() {
        repository.deleteAll();
    }

    @Test
    void getAuditLogs_withoutAuthentication_returns401ProblemJson() {
        given()
                .when()
                .get("/v1/audit-logs")
                .then()
                .statusCode(401)
                .contentType(containsString("application/problem+json"))
                .header(CORRELATION_HEADER, notNullValue())
                .body("status", equalTo(401));
    }

    @Test
    @TestSecurity(user = "visitatore", roles = "ROLE_USER")
    void getAuditLogs_withNonAdminRole_returns403ProblemJson() {
        given()
                .when()
                .get("/v1/audit-logs")
                .then()
                .statusCode(403)
                .contentType(containsString("application/problem+json"))
                .body("status", equalTo(403));
    }

    @Test
    @TestSecurity(user = "keycloak.admin", roles = "admin", augmentors = KeycloakRoleAugmentor.class)
    void getAuditLogs_withRawKeycloakAdminRole_isNormalizedByAugmentorAndReturns200() {
        given()
                .when()
                .get("/v1/audit-logs")
                .then()
                .statusCode(200)
                .body("content", hasSize(0))
                .body("totalElements", equalTo(0))
                .body("totalPages", equalTo(0));
    }

    @Test
    @TestSecurity(user = "admin", roles = "ROLE_ADMIN")
    void kafkaAuditEvents_arePersistedIdempotentlyAndQueryableWithFilters() {
        String event1Json = """
                {
                  "id": "evt-audit-100",
                  "serviceId": "stands-service",
                  "action": "STAND:CREATE",
                  "userId": "user-99",
                  "username": "mario.rossi",
                  "resourceId": "stand-5",
                  "description": "Creata cantina A Cantina",
                  "correlationId": "corr-audit-100",
                  "timestamp": "2026-11-11T15:00:00Z",
                  "metadata": {"category": "FOOD", "capacity": 80}
                }
                """;
        String event2Json = """
                {
                  "id": "evt-audit-200",
                  "serviceId": "events-service",
                  "action": "EVENT:CREATE",
                  "userId": "user-01",
                  "username": "admin.arce",
                  "resourceId": "ed-2026",
                  "description": "Creata edizione 2026",
                  "correlationId": "corr-audit-200",
                  "timestamp": "2026-11-12T10:00:00Z",
                  "metadata": {"editionYear": 2026}
                }
                """;

        ProducerRecord<String, String> record1 = new ProducerRecord<>(AUDIT_TOPIC, "stands-service", event1Json);
        record1.headers().add(CORRELATION_HEADER, "corr-audit-100".getBytes(StandardCharsets.UTF_8));
        // Simula riconsegna At-Least-Once dello stesso id "evt-audit-100"
        ProducerRecord<String, String> duplicateRecord1 = new ProducerRecord<>(AUDIT_TOPIC, "stands-service", event1Json);
        ProducerRecord<String, String> record2 = new ProducerRecord<>(AUDIT_TOPIC, "events-service", event2Json);

        companion.produceStrings().fromRecords(record1, duplicateRecord1, record2).awaitCompletion();

        Awaitility.await()
                .atMost(Duration.ofSeconds(15))
                .untilAsserted(() -> {
                    long count = QuarkusTransaction.requiringNew().call(() -> repository.count());
                    assertThat(count).isEqualTo(2L);
                });

        // 1. Pagina completa ordinata per timestamp,desc (evt-audit-200 poi evt-audit-100)
        given()
                .header(CORRELATION_HEADER, "corr-rest-check")
                .when()
                .get("/v1/audit-logs")
                .then()
                .statusCode(200)
                .header(CORRELATION_HEADER, equalTo("corr-rest-check"))
                .body("totalElements", equalTo(2))
                .body("totalPages", equalTo(1))
                .body("content", hasSize(2))
                .body("content[0].id", equalTo("evt-audit-200"))
                .body("content[1].id", equalTo("evt-audit-100"));

        // 2. Filtri dinamici (serviceId, action, userId, resourceId, from, to)
        given()
                .queryParam("serviceId", "stands-service")
                .queryParam("action", "STAND:CREATE")
                .queryParam("userId", "user-99")
                .queryParam("resourceId", "stand-5")
                .queryParam("from", "2026-11-11T00:00:00Z")
                .queryParam("to", "2026-11-11T23:59:59Z")
                .when()
                .get("/v1/audit-logs")
                .then()
                .statusCode(200)
                .body("totalElements", equalTo(1))
                .body("content[0].id", equalTo("evt-audit-100"))
                .body("content[0].metadata.category", equalTo("FOOD"))
                .body("content[0].metadata.capacity", equalTo(80));

        // 3. Dettaglio singolo per ID (200) e ID inesistente (404 RFC 7807)
        given()
                .when()
                .get("/v1/audit-logs/evt-audit-100")
                .then()
                .statusCode(200)
                .body("id", equalTo("evt-audit-100"))
                .body("username", equalTo("mario.rossi"));

        given()
                .when()
                .get("/v1/audit-logs/non-existent-id")
                .then()
                .statusCode(404)
                .contentType(containsString("application/problem+json"))
                .body("status", equalTo(404));
    }

    @Test
    @TestSecurity(user = "admin", roles = "ROLE_ADMIN")
    void getAuditLogs_withInvalidQueryParams_returns400ProblemJson() {
        given()
                .queryParam("sort", "nonExistentColumn,desc")
                .when()
                .get("/v1/audit-logs")
                .then()
                .statusCode(400)
                .contentType(containsString("application/problem+json"))
                .body("status", equalTo(400));

        given()
                .queryParam("size", 999)
                .when()
                .get("/v1/audit-logs")
                .then()
                .statusCode(400)
                .contentType(containsString("application/problem+json"))
                .body("status", equalTo(400));

        given()
                .queryParam("from", "2026-11-12T00:00:00Z")
                .queryParam("to", "2026-11-10T00:00:00Z")
                .when()
                .get("/v1/audit-logs")
                .then()
                .statusCode(400)
                .contentType(containsString("application/problem+json"))
                .body("status", equalTo(400));
    }

    @Test
    void poisonPillAuditRecord_isRoutedToDlqWithoutBlockingValidEvents() {
        String poisonJson = "{malformed-audit-json";
        String validAfterPoison = """
                {
                  "id": "evt-after-poison-001",
                  "serviceId": "stands-service",
                  "action": "STAND:UPDATE",
                  "timestamp": "2026-11-12T12:00:00Z"
                }
                """;

        ConsumerTask<String, String> dlqRecords = companion.consumeStrings().fromTopics(AUDIT_DLQ_TOPIC, 1);

        companion.produceStrings().fromRecords(
                new ProducerRecord<>(AUDIT_TOPIC, "stands-service", poisonJson),
                new ProducerRecord<>(AUDIT_TOPIC, "stands-service", validAfterPoison)
        ).awaitCompletion();

        dlqRecords.awaitCompletion(Duration.ofSeconds(15));
        ConsumerRecord<String, String> dlqRecord = dlqRecords.getFirstRecord();
        assertThat(dlqRecord.value()).isEqualTo(poisonJson);
        assertThat(dlqRecord.headers().lastHeader("dead-letter-reason")).isNotNull();

        Awaitility.await()
                .atMost(Duration.ofSeconds(15))
                .untilAsserted(() -> {
                    boolean present = QuarkusTransaction.requiringNew()
                            .call(() -> repository.findByIdOptional("evt-after-poison-001").isPresent());
                    assertThat(present).isTrue();
                });
    }

    @Test
    void healthAndPrometheusEndpoints_arePublicAndUp() {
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
                .body(containsString("application=\"audit-service\""));
    }
}
