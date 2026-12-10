package com.ginogipsy.sanmartino.saga.client;

import com.ginogipsy.sanmartino.observability.Logged;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.rest.client.inject.RestClient;

import java.util.UUID;

/**
 * Adapter di dominio verso {@code stands-service} sopra {@link StandsRestClient}.
 */
@Logged
@ApplicationScoped
public class StandsApiClient {

    private final StandsRestClient restClient;

    public StandsApiClient(@RestClient StandsRestClient restClient) {
        this.restClient = restClient;
    }

    /**
     * Verifica che la cantina esista: ritorna {@code true} se 2xx, {@code false} se 404.
     * Propaga le altre eccezioni (5xx dopo retry, timeout, circuit breaker aperto) per innescare la compensazione.
     */
    public boolean standExists(UUID standId) {
        try (Response ignored = restClient.getStand(standId)) {
            return true;
        } catch (NotFoundException ex) {
            return false;
        }
    }
}
