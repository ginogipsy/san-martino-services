package com.ginogipsy.sanmartino.observability;

import com.ginogipsy.sanmartino.observability.audit.AuditEvent;
import com.ginogipsy.sanmartino.observability.audit.AuditPublisher;
import com.ginogipsy.sanmartino.observability.audit.Auditable;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.*;

@QuarkusTest
class QuarkusObservabilityIntegrationTest {

    @Inject
    InMemoryAuditPublisher auditPublisher;

    @Inject
    SampleObservedService observedService;

    @BeforeEach
    void setUp() {
        auditPublisher.clear();
    }

    @Test
    void echoesValidCorrelationIdAndSanitizesInvalidHeader() {
        given()
                .header("X-Correlation-Id", "corr-valid-001")
                .when()
                .get("/test-observability/ping")
                .then()
                .statusCode(200)
                .header("X-Correlation-Id", equalTo("corr-valid-001"))
                .body(equalTo("pong"));

        given()
                .header("X-Correlation-Id", "malicious header with spaces!")
                .when()
                .get("/test-observability/ping")
                .then()
                .statusCode(200)
                .header("X-Correlation-Id", not(equalTo("malicious header with spaces!")));
    }

    @Test
    @TestSecurity(user = "mario.rossi", roles = {"ROLE_STAND_OWNER"})
    void executesLoggedAndAuditableInterceptorsResolvingAuthenticatedUserAndCorrelationId() {
        given()
                .header("X-Correlation-Id", "corr-audit-777")
                .queryParam("name", "borgo")
                .when()
                .post("/test-observability")
                .then()
                .statusCode(200)
                .header("X-Correlation-Id", equalTo("corr-audit-777"))
                .body(equalTo("stand-borgo"));

        assertThat(auditPublisher.events()).hasSize(1);
        AuditEvent event = auditPublisher.events().getFirst();
        assertThat(event.serviceId()).isEqualTo("observability-test");
        assertThat(event.action()).isEqualTo("STAND:CREATE");
        assertThat(event.username()).isEqualTo("mario.rossi");
        assertThat(event.userId()).isEqualTo("mario.rossi");
        assertThat(event.resourceId()).isEqualTo("stand-borgo");
        assertThat(event.description()).isEqualTo("Creata cantina: borgo");
        assertThat(event.correlationId()).isEqualTo("corr-audit-777");
        assertThat(event.metadata()).containsEntry("method",
                SampleObservedService.class.getName() + ".createStand");
    }

    @Test
    void doesNotEmitAuditEventWhenMethodThrowsException() {
        assertThatThrownBy(() -> observedService.failDelete("stand-99"))
                .isInstanceOf(IllegalStateException.class);

        assertThat(auditPublisher.events()).isEmpty();
    }

    @Test
    void exposesPrometheusMetricsWithCommonApplicationTagAndHistogramBuckets() {
        given().when().get("/test-observability/ping").then().statusCode(200);

        given()
                .when()
                .get("/q/metrics")
                .then()
                .statusCode(200)
                .body(containsString("application=\"observability-test\""))
                .body(containsString("http_server_requests_seconds_bucket"));
    }

    @ApplicationScoped
    static class InMemoryAuditPublisher implements AuditPublisher {
        private final List<AuditEvent> events = new CopyOnWriteArrayList<>();

        @Override
        public void publish(AuditEvent event) {
            events.add(event);
        }

        void clear() {
            events.clear();
        }

        List<AuditEvent> events() {
            return events;
        }
    }

    @Logged
    @ApplicationScoped
    static class SampleObservedService {

        @Masked
        @Auditable(
                action = "STAND:CREATE",
                description = "'Creata cantina: ' + #name",
                resourceId = "#result"
        )
        public String createStand(String name, @Masked String secretPin) {
            if (secretPin == null || secretPin.isBlank()) {
                throw new IllegalArgumentException("PIN obbligatorio");
            }
            return "stand-" + name;
        }

        @Auditable(action = "STAND:DELETE", resourceId = "#standId")
        public void failDelete(String standId) {
            throw new IllegalStateException("Impossibile eliminare " + standId);
        }
    }

    @Path("/test-observability")
    @Logged
    @ApplicationScoped
    public static class SampleObservedResource {

        private final SampleObservedService service;

        @Inject
        public SampleObservedResource(SampleObservedService service) {
            this.service = service;
        }

        @POST
        @Produces(MediaType.TEXT_PLAIN)
        public String create(@QueryParam("name") String name) {
            return service.createStand(name, "1234");
        }

        @GET
        @Path("/ping")
        @Produces(MediaType.TEXT_PLAIN)
        public String ping() {
            return "pong";
        }
    }
}
