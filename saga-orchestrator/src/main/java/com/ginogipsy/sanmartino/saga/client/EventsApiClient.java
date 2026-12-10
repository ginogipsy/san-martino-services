package com.ginogipsy.sanmartino.saga.client;

import com.ginogipsy.sanmartino.observability.Logged;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.rest.client.inject.RestClient;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Adapter di dominio verso {@code events-service} sopra {@link EventsRestClient}.
 */
@Logged
@ApplicationScoped
public class EventsApiClient {

    private final EventsRestClient restClient;

    public EventsApiClient(@RestClient EventsRestClient restClient) {
        this.restClient = restClient;
    }

    public CreatedEvent createEvent(EventCreateRequest request) {
        EventsRestClient.CreateEventPayload payload = new EventsRestClient.CreateEventPayload(
                request.name(),
                request.place(),
                request.startDate(),
                request.endDate(),
                new EventsRestClient.LocalizedDescriptionPayload(
                        request.descriptionIt(),
                        request.descriptionEn()
                )
        );
        EventsRestClient.CreatedEventDto created = restClient.createEvent(payload);
        if (created == null || created.id() == null) {
            throw new IllegalStateException("Empty response from events-service");
        }
        return new CreatedEvent(created.id(), created.name());
    }

    /**
     * Compensa l'evento creato nello step 1.
     * Se {@code events-service} risponde {@code 404 Not Found} (es. retry dopo una prima DELETE
     * gia' eseguita prima di un timeout di rete), l'assenza della risorsa equivale a compensazione riuscita.
     */
    public void deleteEvent(UUID eventId) {
        try (Response ignored = restClient.deleteEvent(eventId)) {
            // 2xx: eliminato con successo
        } catch (NotFoundException ignored) {
            // Idempotenza della compensazione: l'evento risulta gia' rimosso
        }
    }

    public record CreatedEvent(UUID id, String name) {
    }

    public record EventCreateRequest(
            String name,
            String place,
            LocalDate startDate,
            LocalDate endDate,
            String descriptionIt,
            String descriptionEn
    ) {
    }
}
