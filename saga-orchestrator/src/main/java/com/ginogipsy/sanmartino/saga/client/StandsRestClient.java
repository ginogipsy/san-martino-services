package com.ginogipsy.sanmartino.saga.client;

import io.quarkus.rest.client.reactive.ClientExceptionMapper;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.faulttolerance.CircuitBreaker;
import org.eclipse.microprofile.faulttolerance.Retry;
import org.eclipse.microprofile.faulttolerance.Timeout;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

import java.util.UUID;

/**
 * Client HTTP dichiarativo MicroProfile ({@code ArC} build-time su Eclipse Vert.x) verso {@code stands-service}.
 */
@Path("/v1/stands")
@RegisterRestClient(configKey = "stands-api")
public interface StandsRestClient {

    @ClientExceptionMapper
    static RuntimeException toException(Response response) {
        int status = response.getStatus();
        if (status == Response.Status.NOT_FOUND.getStatusCode()) {
            return new NotFoundException("Stand not found (HTTP 404)");
        }
        if (status == Response.Status.BAD_REQUEST.getStatusCode()) {
            return new BadRequestException("Invalid stand request (HTTP 400)");
        }
        if (status >= 400 && status < 500) {
            return new ClientErrorException("Stands service client error: HTTP " + status, status);
        }
        if (status >= 500) {
            return new ServerErrorException("Stands service server error: HTTP " + status, status);
        }
        return null;
    }

    /**
     * Verifica esistenza cantina (GET idempotente): riprova automaticamente fino a 2 volte
     * su errori transitori (5xx/timeout/rete), ma interrompe subito su 4xx ({@code 404 Not Found})
     * senza inquinare la finestra del {@link CircuitBreaker}.
     */
    @GET
    @Path("/{id}")
    @Produces(MediaType.APPLICATION_JSON)
    @Timeout(3000)
    @Retry(
            maxRetries = 2,
            delay = 100,
            jitter = 30,
            abortOn = ClientErrorException.class
    )
    @CircuitBreaker(
            requestVolumeThreshold = 8,
            failureRatio = 0.5,
            delay = 10000,
            skipOn = ClientErrorException.class
    )
    Response getStand(@PathParam("id") UUID standId);
}
