package com.ginogipsy.sanmartino.saga.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.quarkus.rest.client.reactive.ClientExceptionMapper;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.faulttolerance.CircuitBreaker;
import org.eclipse.microprofile.faulttolerance.Retry;
import org.eclipse.microprofile.faulttolerance.Timeout;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Client HTTP dichiarativo MicroProfile ({@code ArC} build-time su Eclipse Vert.x) verso {@code events-service}.
 *
 * <p>Propaga automaticamente {@code X-Correlation-Id} (tramite {@code CorrelationIdClientRequestFilter})
 * e il contesto W3C {@code traceparent} di OpenTelemetry.
 */
@Path("/v1/events")
@RegisterRestClient(configKey = "events-api")
public interface EventsRestClient {

    @ClientExceptionMapper
    static RuntimeException toException(Response response) {
        int status = response.getStatus();
        if (status == Response.Status.NOT_FOUND.getStatusCode()) {
            return new NotFoundException("Event not found (HTTP 404)");
        }
        if (status == Response.Status.BAD_REQUEST.getStatusCode()) {
            return new BadRequestException("Invalid event request (HTTP 400)");
        }
        if (status >= 400 && status < 500) {
            return new ClientErrorException("Events service client error: HTTP " + status, status);
        }
        if (status >= 500) {
            return new ServerErrorException("Events service server error: HTTP " + status, status);
        }
        return null;
    }

    /**
     * Creazione evento (NON idempotente): protetta da {@link Timeout} e {@link CircuitBreaker},
     * ma deliberatamente SENZA {@link Retry} per evitare duplicazioni in caso di read-timeout dopo commit remoto.
     */
    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Timeout(4000)
    @CircuitBreaker(
            requestVolumeThreshold = 8,
            failureRatio = 0.5,
            delay = 10000,
            skipOn = ClientErrorException.class
    )
    CreatedEventDto createEvent(CreateEventPayload payload);

    /**
     * Compensazione evento (DELETE idempotente): protetta da {@link Timeout} e {@link Retry}
     * sui guasti transitori di rete o 5xx per massimizzare il successo del rollback distribuito.
     */
    @DELETE
    @Path("/{id}")
    @Timeout(4000)
    @Retry(
            maxRetries = 3,
            delay = 100,
            jitter = 30,
            abortOn = ClientErrorException.class
    )
    Response deleteEvent(@PathParam("id") UUID eventId);

    record LocalizedDescriptionPayload(String it, String en) {
    }

    record CreateEventPayload(
            String name,
            String place,
            LocalDate startDate,
            LocalDate endDate,
            LocalizedDescriptionPayload description
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record CreatedEventDto(UUID id, String name) {
    }
}
