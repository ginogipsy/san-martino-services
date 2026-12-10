package com.ginogipsy.sanmartino.saga.api;

import com.ginogipsy.sanmartino.saga.domain.OutboxStatus;
import com.ginogipsy.sanmartino.saga.domain.SagaOutboxEventEntity;
import com.ginogipsy.sanmartino.saga.domain.SagaOutboxRepository;
import com.ginogipsy.sanmartino.saga.domain.SagaRepository;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.kafka.InjectKafkaCompanion;
import io.quarkus.test.kafka.KafkaCompanionResource;
import io.restassured.http.ContentType;
import io.smallrye.reactive.messaging.kafka.companion.ConsumerTask;
import io.smallrye.reactive.messaging.kafka.companion.KafkaCompanion;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.OffsetResetStrategy;
import org.apache.kafka.common.header.Header;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;

@QuarkusTest
@QuarkusTestResource(KafkaCompanionResource.class)
@QuarkusTestResource(SagaResourceIntegrationTest.StubDownstreamServicesResource.class)
class SagaResourceIntegrationTest {

    private static final String SAGA_EVENTS_TOPIC = "sanmartino.saga.events";
    private static final String AUDIT_EVENTS_TOPIC = "sanmartino.audit.events";
    private static final String CORRELATION_HEADER = "X-Correlation-Id";

    private static final UUID STAND_OK_1 = UUID.fromString("22222222-2222-2222-2222-000000000001");
    private static final UUID STAND_OK_2 = UUID.fromString("22222222-2222-2222-2222-000000000002");
    private static final UUID STAND_FLAKY = UUID.fromString("22222222-2222-2222-2222-000000000503");
    private static final UUID STAND_MISSING = UUID.fromString("22222222-2222-2222-2222-000000000404");

    @InjectKafkaCompanion
    KafkaCompanion companion;

    @Inject
    SagaRepository sagaRepository;

    @Inject
    SagaOutboxRepository outboxRepository;

    private static String validSagaPayload(String eventName, List<UUID> standIds) {
        String standsJson = standIds.stream()
                .map(id -> "\"" + id + "\"")
                .reduce((a, b) -> a + "," + b)
                .orElse("");
        return """
                {
                  "event": {
                    "name": "%s",
                    "place": "Centro Storico di Arce",
                    "startDate": "2027-11-12",
                    "endDate": "2027-11-14",
                    "description": {
                      "it": "Le Cantine di San Martino",
                      "en": "San Martino Wineries Festival"
                    }
                  },
                  "standIds": [%s]
                }
                """.formatted(eventName, standsJson);
    }

    @BeforeEach
    @Transactional
    void resetState() {
        outboxRepository.deleteAll();
        sagaRepository.deleteAll();
        StubDownstreamServicesResource.resetBehavior();
    }

    @Test
    void happyPath_createsEventValidatesStandsPersistsOutboxAndPublishesToKafkaWithCorrelationId() {
        String correlationId = "corr-saga-happy-" + UUID.randomUUID();

        String sagaIdStr = given()
                .contentType(ContentType.JSON)
                .header(CORRELATION_HEADER, correlationId)
                .body(validSagaPayload("Edizione 2027", List.of(STAND_OK_1, STAND_OK_2)))
                .when()
                .post("/v1/sagas/create-event-with-stands")
                .then()
                .statusCode(200)
                .header(CORRELATION_HEADER, equalTo(correlationId))
                .body("status", equalTo("COMPLETED"))
                .body("createdEventId", notNullValue())
                .body("steps", hasSize(3))
                .body("steps[0].name", equalTo("createEvent"))
                .body("steps[0].status", equalTo("COMPLETED"))
                .body("steps[1].name", equalTo("validateStands"))
                .body("steps[1].status", equalTo("COMPLETED"))
                .body("steps[2].name", equalTo("registerParticipations"))
                .body("steps[2].status", equalTo("COMPLETED"))
                .body("participations", hasSize(2))
                .extract()
                .path("id");

        UUID sagaId = UUID.fromString(sagaIdStr);

        // Verifica propagazione reale di X-Correlation-Id via @RegisterRestClient verso i servizi downstream
        assertThat(StubDownstreamServicesResource.RECEIVED_CORRELATION_IDS)
                .contains(correlationId);

        // Verifica Transactional Outbox su PostgreSQL 17: riga presente e marcata PUBLISHED
        List<SagaOutboxEventEntity> outboxRows = loadOutboxRows();
        assertThat(outboxRows).hasSize(1);
        assertThat(outboxRows.getFirst().getSagaId()).isEqualTo(sagaId);
        assertThat(outboxRows.getFirst().getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        assertThat(outboxRows.getFirst().getAttempts()).isEqualTo(1);
        assertThat(outboxRows.getFirst().getPublishedAt()).isNotNull();

        try (ConsumerTask<String, String> sagaEvents = companion.consumeStrings()
                .withGroupId("saga-happy-" + UUID.randomUUID())
                .withOffsetReset(OffsetResetStrategy.EARLIEST)
                .fromTopics(SAGA_EVENTS_TOPIC);
             ConsumerTask<String, String> auditEvents = companion.consumeStrings()
                     .withGroupId("audit-happy-" + UUID.randomUUID())
                     .withOffsetReset(OffsetResetStrategy.EARLIEST)
                     .fromTopics(AUDIT_EVENTS_TOPIC)) {

            // Verifica ricezione evento su Kafka sanmartino.saga.events con header X-Correlation-Id
            Awaitility.await()
                    .atMost(Duration.ofSeconds(10))
                    .untilAsserted(() -> {
                        ConsumerRecord<String, String> matchedSagaRecord = sagaEvents.getRecords().stream()
                                .filter(r -> sagaIdStr.equals(r.key()))
                                .findFirst()
                                .orElse(null);
                        assertThat(matchedSagaRecord).isNotNull();
                        assertThat(matchedSagaRecord.value())
                                .containsPattern("\"status\"\\s*:\\s*\"COMPLETED\"")
                                .contains(sagaIdStr);
                        Header corrHeader = matchedSagaRecord.headers().lastHeader(CORRELATION_HEADER);
                        assertThat(corrHeader).isNotNull();
                        assertThat(new String(corrHeader.value(), StandardCharsets.UTF_8)).isEqualTo(correlationId);
                    });

            // Verifica emissione audit trail @Auditable su sanmartino.audit.events
            Awaitility.await()
                    .atMost(Duration.ofSeconds(10))
                    .untilAsserted(() -> assertThat(auditEvents.getRecords())
                            .anySatisfy(r -> assertThat(r.value())
                                    .contains("SAGA:CREATE_EVENT_WITH_STANDS")
                                    .contains(sagaIdStr)));
        }
    }

    @Test
    void transient503OnStandValidation_isRetriedBySmallRyeFaultToleranceAndCompletesWithoutCompensation() {
        StubDownstreamServicesResource.failFirstStandCallWith503 = true;

        given()
                .contentType(ContentType.JSON)
                .body(validSagaPayload("Edizione Resiliente", List.of(STAND_FLAKY)))
                .when()
                .post("/v1/sagas/create-event-with-stands")
                .then()
                .statusCode(200)
                .body("status", equalTo("COMPLETED"))
                .body("participations", hasSize(1));

        assertThat(StubDownstreamServicesResource.standCallsCount(STAND_FLAKY)).isEqualTo(2);
        assertThat(StubDownstreamServicesResource.DELETE_EVENT_CALLS.get()).isZero();
    }

    @Test
    void missingStand404_abortsRetryImmediatelyAndCompensatesCreatedEventWithRetryOnDelete503() {
        StubDownstreamServicesResource.failFirstDeleteEventWith503 = true;

        String sagaIdStr = given()
                .contentType(ContentType.JSON)
                .body(validSagaPayload("Edizione Compensata", List.of(STAND_OK_1, STAND_MISSING)))
                .when()
                .post("/v1/sagas/create-event-with-stands")
                .then()
                .statusCode(422)
                .body("status", equalTo("COMPENSATED"))
                .body("steps[0].name", equalTo("createEvent"))
                .body("steps[0].status", equalTo("COMPENSATED"))
                .body("steps[1].name", equalTo("validateStands"))
                .body("steps[1].status", equalTo("FAILED"))
                .body("participations", empty())
                .body("message", containsString("Compensated"))
                .extract()
                .path("id");

        // abortOn = ClientErrorException.class: il 404 NON viene ritentato inutilmente
        assertThat(StubDownstreamServicesResource.standCallsCount(STAND_MISSING)).isEqualTo(1);
        // Il 503 transitorio sulla DELETE di compensazione viene invece ritentato e superato!
        assertThat(StubDownstreamServicesResource.DELETE_EVENT_CALLS.get()).isEqualTo(2);

        try (ConsumerTask<String, String> sagaEvents = companion.consumeStrings()
                .withGroupId("saga-comp-" + UUID.randomUUID())
                .withOffsetReset(OffsetResetStrategy.EARLIEST)
                .fromTopics(SAGA_EVENTS_TOPIC)) {
            Awaitility.await()
                    .atMost(Duration.ofSeconds(10))
                    .untilAsserted(() -> assertThat(sagaEvents.getRecords())
                            .anySatisfy(r -> {
                                assertThat(r.key()).isEqualTo(sagaIdStr);
                                assertThat(r.value()).containsPattern("\"status\"\\s*:\\s*\"COMPENSATED\"");
                            }));
        }
    }

    @Test
    void compensation404AlreadyDeleted_isTreatedAsIdempotentCompensationSuccess() {
        StubDownstreamServicesResource.deleteEventStatus = 404;

        given()
                .contentType(ContentType.JSON)
                .body(validSagaPayload("Edizione Delete Idempotente", List.of(STAND_MISSING)))
                .when()
                .post("/v1/sagas/create-event-with-stands")
                .then()
                .statusCode(422)
                .body("status", equalTo("COMPENSATED"))
                .body("steps[0].status", equalTo("COMPENSATED"));

        assertThat(StubDownstreamServicesResource.DELETE_EVENT_CALLS.get()).isEqualTo(1);
    }

    @Test
    void createEvent503_doesNotRetryNonIdempotentPostAndMarksSagaFailedWithOutbox() {
        StubDownstreamServicesResource.createEventStatus = 503;

        given()
                .contentType(ContentType.JSON)
                .body(validSagaPayload("Edizione Eventi Down", List.of(STAND_OK_1)))
                .when()
                .post("/v1/sagas/create-event-with-stands")
                .then()
                .statusCode(422)
                .body("status", equalTo("FAILED"))
                .body("steps", hasSize(1))
                .body("steps[0].status", equalTo("FAILED"));

        // Nessun @Retry cieco su POST /v1/events (operazione non idempotente)
        assertThat(StubDownstreamServicesResource.CREATE_EVENT_CALLS.get()).isEqualTo(1);
        assertThat(loadOutboxRows()).hasSize(1);
    }

    @Test
    void queryEndpoints_validationRfc7807_andObservabilityHealthMetricsWorkAsExpected() {
        String createdSagaId = given()
                .contentType(ContentType.JSON)
                .body(validSagaPayload("Edizione Query", List.of(STAND_OK_1)))
                .when()
                .post("/v1/sagas/create-event-with-stands")
                .then()
                .statusCode(200)
                .extract()
                .path("id");

        given()
                .when()
                .get("/v1/sagas/{id}", createdSagaId)
                .then()
                .statusCode(200)
                .body("id", equalTo(createdSagaId))
                .body("status", equalTo("COMPLETED"));

        given()
                .when()
                .get("/v1/sagas")
                .then()
                .statusCode(200)
                .body("$", hasSize(1))
                .body("[0].id", equalTo(createdSagaId));

        // 404 RFC 7807 Problem Details
        given()
                .when()
                .get("/v1/sagas/{id}", UUID.randomUUID())
                .then()
                .statusCode(404)
                .contentType(containsString("application/problem+json"))
                .body("status", equalTo(404))
                .body("title", equalTo("Saga not found"));

        // 400 RFC 7807 su endDate < startDate
        given()
                .contentType(ContentType.JSON)
                .body("""
                        {
                          "event": {
                            "name": "Date Invertite",
                            "place": "Arce",
                            "startDate": "2027-11-15",
                            "endDate": "2027-11-10",
                            "description": { "it": "IT", "en": "EN" }
                          },
                          "standIds": []
                        }
                        """)
                .when()
                .post("/v1/sagas/create-event-with-stands")
                .then()
                .statusCode(400)
                .contentType(containsString("application/problem+json"))
                .body("status", equalTo(400));

        // SmallRye Health & Prometheus Metrics (/q/health/ready, /q/metrics con Fault Tolerance)
        given().when().get("/q/health/ready").then().statusCode(200);
        given().when().get("/q/metrics").then().statusCode(200).body(containsString("saga-orchestrator"));
    }

    @Transactional
    List<SagaOutboxEventEntity> loadOutboxRows() {
        return outboxRepository.listAll();
    }

    /**
     * Stub HTTP server leggero in-process (JDK {@link HttpServer}) per simulare {@code events-service}
     * e {@code stands-service} sul wire reale (esercitando {@code @RegisterRestClient}, filtri header
     * e interceptor SmallRye Fault Tolerance {@code @Timeout}/{@code @Retry}/{@code @CircuitBreaker}).
     */
    public static class StubDownstreamServicesResource implements QuarkusTestResourceLifecycleManager {

        static final AtomicInteger CREATE_EVENT_CALLS = new AtomicInteger();
        static final AtomicInteger DELETE_EVENT_CALLS = new AtomicInteger();
        static final Map<String, AtomicInteger> STAND_CALLS = new ConcurrentHashMap<>();
        static final List<String> RECEIVED_CORRELATION_IDS = new CopyOnWriteArrayList<>();

        static volatile int createEventStatus = 201;
        static volatile int deleteEventStatus = 204;
        static volatile boolean failFirstStandCallWith503;
        static volatile boolean failFirstDeleteEventWith503;

        private HttpServer server;

        static void resetBehavior() {
            CREATE_EVENT_CALLS.set(0);
            DELETE_EVENT_CALLS.set(0);
            STAND_CALLS.clear();
            RECEIVED_CORRELATION_IDS.clear();
            createEventStatus = 201;
            deleteEventStatus = 204;
            failFirstStandCallWith503 = false;
            failFirstDeleteEventWith503 = false;
        }

        static int standCallsCount(UUID standId) {
            AtomicInteger counter = STAND_CALLS.get(standId.toString());
            return counter == null ? 0 : counter.get();
        }

        private static void handleEvents(HttpExchange exchange) throws IOException {
            captureCorrelationHeader(exchange);
            String method = exchange.getRequestMethod();
            if ("POST".equalsIgnoreCase(method)) {
                CREATE_EVENT_CALLS.incrementAndGet();
                int status = createEventStatus;
                if (status >= 200 && status < 300) {
                    String json = "{\"id\":\"" + UUID.randomUUID() + "\",\"name\":\"Stub Event\"}";
                    respondJson(exchange, status, json);
                } else {
                    respondJson(exchange, status, "{\"title\":\"Upstream failure\",\"status\":" + status + "}");
                }
                return;
            }
            if ("DELETE".equalsIgnoreCase(method)) {
                int attempt = DELETE_EVENT_CALLS.incrementAndGet();
                if (failFirstDeleteEventWith503 && attempt == 1) {
                    respondJson(exchange, 503, "{\"title\":\"Temporary outage\",\"status\":503}");
                    return;
                }
                int status = deleteEventStatus;
                if (status == 204) {
                    exchange.sendResponseHeaders(204, -1);
                    exchange.close();
                } else {
                    respondJson(exchange, status, "{\"title\":\"Delete error\",\"status\":" + status + "}");
                }
                return;
            }
            exchange.sendResponseHeaders(405, -1);
            exchange.close();
        }

        private static void handleStands(HttpExchange exchange) throws IOException {
            captureCorrelationHeader(exchange);
            String path = exchange.getRequestURI().getPath();
            String standId = path.substring(path.lastIndexOf('/') + 1);
            int attempt = STAND_CALLS.computeIfAbsent(standId, k -> new AtomicInteger()).incrementAndGet();

            if (STAND_MISSING.toString().equals(standId)) {
                respondJson(exchange, 404, "{\"title\":\"Stand not found\",\"status\":404}");
                return;
            }
            if (STAND_FLAKY.toString().equals(standId) && failFirstStandCallWith503 && attempt == 1) {
                respondJson(exchange, 503, "{\"title\":\"Temporary stand outage\",\"status\":503}");
                return;
            }
            respondJson(exchange, 200, "{\"id\":\"" + standId + "\",\"name\":\"Cantina Stub\"}");
        }

        private static void captureCorrelationHeader(HttpExchange exchange) {
            String corr = exchange.getRequestHeaders().getFirst(CORRELATION_HEADER);
            if (corr != null && !corr.isBlank()) {
                RECEIVED_CORRELATION_IDS.add(corr);
            }
        }

        private static void respondJson(HttpExchange exchange, int status, String body) throws IOException {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        }

        @Override
        public Map<String, String> start() {
            try {
                server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
                server.createContext("/v1/events", StubDownstreamServicesResource::handleEvents);
                server.createContext("/v1/stands/", StubDownstreamServicesResource::handleStands);
                server.start();
                String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
                return Map.of(
                        "quarkus.rest-client.events-api.url", baseUrl,
                        "quarkus.rest-client.stands-api.url", baseUrl
                );
            } catch (IOException ex) {
                throw new IllegalStateException("Failed to start stub HTTP server", ex);
            }
        }

        @Override
        public void stop() {
            if (server != null) {
                server.stop(0);
            }
        }
    }
}
