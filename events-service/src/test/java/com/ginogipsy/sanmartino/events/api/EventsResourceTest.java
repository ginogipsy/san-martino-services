package com.ginogipsy.sanmartino.events.api;

import com.ginogipsy.sanmartino.observability.audit.AuditEvent;
import com.ginogipsy.sanmartino.observability.audit.AuditPublisher;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
class EventsResourceTest {

    private static final String ARCE_2026_ID = "11111111-1111-1111-1111-000000002026";
    private static final String UNKNOWN_ID = "99999999-9999-9999-9999-999999999999";

    @Inject
    RecordingAuditPublisher auditPublisher;

    @BeforeEach
    void resetAuditEvents() {
        auditPublisher.clear();
    }

    @Test
    void listEvents_returnsSeededArceEditionsAndPropagatesCorrelationId() {
        given()
                .header("X-Correlation-Id", "corr-events-001")
                .when()
                .get("/v1/events")
                .then()
                .statusCode(200)
                .header("X-Correlation-Id", equalTo("corr-events-001"))
                .contentType(ContentType.JSON)
                .body("size()", greaterThanOrEqualTo(5))
                .body("name", hasItem("Le cantine di San Martino 2026"))
                .body("name", hasItem("Le cantine di San Martino 2014"));
    }

    @Test
    void getEvent_returnsArce2026() {
        given()
                .when()
                .get("/v1/events/" + ARCE_2026_ID)
                .then()
                .statusCode(200)
                .contentType(ContentType.JSON)
                .body("id", equalTo(ARCE_2026_ID))
                .body("name", equalTo("Le cantine di San Martino 2026"))
                .body("place", equalTo("Arce (FR) — centro storico"))
                .body("description.it", containsString("Edizione 2026"))
                .body("createdAt", notNullValue())
                .body("updatedAt", notNullValue());
    }

    @Test
    void getEvent_unknown_returns404ProblemJson() {
        given()
                .when()
                .get("/v1/events/" + UNKNOWN_ID)
                .then()
                .statusCode(404)
                .contentType("application/problem+json")
                .body("status", equalTo(404))
                .body("title", equalTo("Event not found"))
                .body("detail", containsString(UNKNOWN_ID))
                .body("instance", equalTo("/v1/events/" + UNKNOWN_ID));
    }

    @Test
    void listEvents_invalidStatus_returns400ProblemJson() {
        given()
                .queryParam("status", "INVALID_STATUS")
                .when()
                .get("/v1/events")
                .then()
                .statusCode(400)
                .contentType("application/problem+json")
                .body("status", equalTo(400));
    }

    @Test
    void createUpdateFilterAndDeleteEvent_fullLifecycleWithAuditTrail() {
        String createBody = """
                {
                  "name": "Le cantine di San Martino 2099",
                  "place": "Arce (FR)",
                  "startDate": "2099-11-13",
                  "endDate": "2099-11-14",
                  "description": { "it": "Descrizione IT 2099", "en": "EN description 2099" }
                }
                """;

        String createdId = given()
                .header("X-Correlation-Id", "corr-create-2099")
                .contentType(ContentType.JSON)
                .body(createBody)
                .when()
                .post("/v1/events")
                .then()
                .statusCode(201)
                .header("Location", containsString("/v1/events/"))
                .body("id", notNullValue())
                .body("name", equalTo("Le cantine di San Martino 2099"))
                .body("status", equalTo("UPCOMING"))
                .body("createdAt", notNullValue())
                .body("updatedAt", notNullValue())
                .extract()
                .path("id");

        given()
                .queryParam("status", "UPCOMING")
                .when()
                .get("/v1/events")
                .then()
                .statusCode(200)
                .body("id", hasItem(createdId));

        given()
                .queryParam("status", "PAST")
                .when()
                .get("/v1/events")
                .then()
                .statusCode(200)
                .body("id", hasItem("11111111-1111-1111-1111-000000002014"));

        String updateBody = """
                {
                  "name": "Le cantine di San Martino 2099 — Edizione Speciale",
                  "place": "Arce (FR) — Borgo Murata",
                  "startDate": "2099-11-13",
                  "endDate": "2099-11-15",
                  "description": { "it": "Descrizione aggiornata", "en": "Updated description" }
                }
                """;

        given()
                .contentType(ContentType.JSON)
                .body(updateBody)
                .when()
                .put("/v1/events/" + createdId)
                .then()
                .statusCode(200)
                .body("id", equalTo(createdId))
                .body("name", equalTo("Le cantine di San Martino 2099 — Edizione Speciale"))
                .body("endDate", equalTo("2099-11-15"));

        given()
                .when()
                .delete("/v1/events/" + createdId)
                .then()
                .statusCode(204);

        given()
                .when()
                .get("/v1/events/" + createdId)
                .then()
                .statusCode(404);

        List<AuditEvent> events = auditPublisher.events();
        assertEquals(3, events.size());
        assertEquals("EVENT:CREATE", events.get(0).action());
        assertEquals(createdId, events.get(0).resourceId());
        assertEquals("corr-create-2099", events.get(0).correlationId());
        assertEquals("EVENT:UPDATE", events.get(1).action());
        assertEquals(createdId, events.get(1).resourceId());
        assertEquals("EVENT:DELETE", events.get(2).action());
        assertEquals(createdId, events.get(2).resourceId());
    }

    @Test
    void createEvent_endDateBeforeStartDate_returns400ProblemJsonWithoutAuditEvent() {
        String invalidDatesBody = """
                {
                  "name": "Edizione Date Invertite",
                  "place": "Arce (FR)",
                  "startDate": "2099-11-15",
                  "endDate": "2099-11-14",
                  "description": { "it": "IT", "en": "EN" }
                }
                """;

        given()
                .contentType(ContentType.JSON)
                .body(invalidDatesBody)
                .when()
                .post("/v1/events")
                .then()
                .statusCode(400)
                .contentType("application/problem+json")
                .body("status", equalTo(400))
                .body("detail", containsString("endDate"));

        assertTrue(auditPublisher.events().isEmpty());
    }

    @Test
    void createEvent_missingRequiredFields_returns400ProblemJson() {
        given()
                .contentType(ContentType.JSON)
                .body("{\"name\":\"\"}")
                .when()
                .post("/v1/events")
                .then()
                .statusCode(400)
                .contentType("application/problem+json")
                .body("status", equalTo(400))
                .body("title", equalTo("Validation failed"));

        assertTrue(auditPublisher.events().isEmpty());
    }

    @Test
    void updateAndDelete_unknown_return404WithoutAuditEvents() {
        String updateBody = """
                {
                  "name": "Edizione Fantasma",
                  "place": "Arce (FR)",
                  "startDate": "2099-11-13",
                  "endDate": "2099-11-14",
                  "description": { "it": "IT", "en": "EN" }
                }
                """;

        given()
                .contentType(ContentType.JSON)
                .body(updateBody)
                .when()
                .put("/v1/events/" + UNKNOWN_ID)
                .then()
                .statusCode(404)
                .contentType("application/problem+json");

        given()
                .when()
                .delete("/v1/events/" + UNKNOWN_ID)
                .then()
                .statusCode(404)
                .contentType("application/problem+json");

        assertTrue(auditPublisher.events().isEmpty());
    }

    @Test
    void healthAndMetricsEndpoints_areExposedAndTagged() {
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
                .body(containsString("application=\"events-service\""))
                .body(containsString("http_server_requests_seconds_bucket"));
    }

    /**
     * Sostituisce automaticamente il {@code @DefaultBean NoOpAuditPublisher} di
     * {@code common-observability-quarkus} nel contesto {@code @QuarkusTest}.
     */
    @ApplicationScoped
    static class RecordingAuditPublisher implements AuditPublisher {

        private final List<AuditEvent> recorded = new CopyOnWriteArrayList<>();

        @Override
        public void publish(AuditEvent event) {
            recorded.add(event);
        }

        List<AuditEvent> events() {
            return List.copyOf(recorded);
        }

        void clear() {
            recorded.clear();
        }
    }
}
