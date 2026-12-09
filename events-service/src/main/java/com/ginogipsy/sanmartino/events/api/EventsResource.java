package com.ginogipsy.sanmartino.events.api;

import com.ginogipsy.sanmartino.events.api.generated.EventsApi;
import com.ginogipsy.sanmartino.events.api.generated.model.Event;
import com.ginogipsy.sanmartino.events.api.generated.model.EventCreate;
import com.ginogipsy.sanmartino.events.api.generated.model.EventStatus;
import com.ginogipsy.sanmartino.events.api.generated.model.EventUpdate;
import com.ginogipsy.sanmartino.events.domain.EventEntity;
import com.ginogipsy.sanmartino.events.service.EventService;
import com.ginogipsy.sanmartino.observability.Logged;
import io.smallrye.common.annotation.RunOnVirtualThread;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Response;

import java.net.URI;
import java.util.List;
import java.util.UUID;

/**
 * Risorsa Jakarta REST ({@code /v1/events}) su Quarkus 3.40 LTS.
 *
 * <p>Implementa il contratto API-First {@link EventsApi} generato da {@code api/events-api.yaml}
 * ed esegue l'I/O bloccante JDBC (Agroal/PostgreSQL) su <b>Java 25 Virtual Threads</b>
 * ({@link RunOnVirtualThread}), mantenendo liberi gli event-loop thread di Eclipse Vert.x
 * senza richiedere driver reattivi o programmazione basata su callback.
 */
@Path("/v1/events")
@Logged
@ApplicationScoped
@RunOnVirtualThread
public class EventsResource implements EventsApi {

    private final EventService eventService;
    private final EventMapper eventMapper;

    @Inject
    public EventsResource(EventService eventService, EventMapper eventMapper) {
        this.eventService = eventService;
        this.eventMapper = eventMapper;
    }

    @Override
    public Response listEvents(EventStatus status) {
        List<EventEntity> entities = switch (status) {
            case UPCOMING -> eventService.findUpcoming();
            case PAST -> eventService.findPast();
            case null -> eventService.findAll();
        };
        List<Event> payload = entities.stream().map(eventMapper::toApi).toList();
        return Response.ok(payload).build();
    }

    @Override
    public Response createEvent(@Valid @NotNull EventCreate eventCreate) {
        EventEntity saved = eventService.create(eventMapper.fromCreate(eventCreate));
        Event body = eventMapper.toApi(saved);
        return Response.created(URI.create("/v1/events/" + saved.getId()))
                .entity(body)
                .build();
    }

    @Override
    public Response getEvent(UUID id) {
        return Response.ok(eventMapper.toApi(eventService.findById(id))).build();
    }

    @Override
    public Response updateEvent(UUID id, @Valid @NotNull EventUpdate eventUpdate) {
        EventEntity updated = eventService.update(id, eventMapper.fromUpdate(eventUpdate));
        return Response.ok(eventMapper.toApi(updated)).build();
    }

    @Override
    public Response deleteEvent(UUID id) {
        eventService.delete(id);
        return Response.noContent().build();
    }
}
