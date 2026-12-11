package com.ginogipsy.sanmartino.stands.api;

import com.ginogipsy.sanmartino.observability.Logged;
import com.ginogipsy.sanmartino.stands.api.generated.StandsApi;
import com.ginogipsy.sanmartino.stands.api.generated.model.*;
import com.ginogipsy.sanmartino.stands.domain.StandEntity;
import com.ginogipsy.sanmartino.stands.service.StandKeypadService;
import com.ginogipsy.sanmartino.stands.service.StandService;
import io.smallrye.common.annotation.RunOnVirtualThread;
import jakarta.annotation.security.RolesAllowed;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Logged
@Path("/v1/stands")
@ApplicationScoped
@RunOnVirtualThread
public class StandsResource implements StandsApi {

    private final StandService service;
    private final StandKeypadService keypadService;
    private final StandMapper mapper;
    private final String googleMapsApiKey;

    @Inject
    public StandsResource(
            StandService service,
            StandKeypadService keypadService,
            StandMapper mapper,
            @ConfigProperty(name = "GOOGLE_MAPS_API_KEY") Optional<String> googleMapsApiKey
    ) {
        this.service = service;
        this.keypadService = keypadService;
        this.mapper = mapper;
        this.googleMapsApiKey = googleMapsApiKey.map(String::trim).orElse("");
    }

    @Override
    public Response getStandsPublicConfig() {
        PublicConfigResponse response = new PublicConfigResponse();
        response.setGoogleMapsApiKey(googleMapsApiKey);
        return Response.ok(response).build();
    }

    @Override
    public Response listStands(UUID eventId, Boolean includeNonParticipating) {
        UUID targetEventId = StandService.resolveEventId(eventId);
        Map<UUID, StandKeypadService.StandQueueSnapshot> queueSnapshots = keypadService.loadQueueSnapshotsByStandId();
        List<StandSummary> body = service.findAll(targetEventId, Boolean.TRUE.equals(includeNonParticipating))
                .stream()
                .map(entity -> mapper.toSummary(
                        entity,
                        queueSnapshots.getOrDefault(entity.getId(), StandKeypadService.StandQueueSnapshot.EMPTY)
                ))
                .toList();
        return Response.ok(body).build();
    }

    @Override
    public Response searchStands(
            String q,
            MenuKind kind,
            Boolean onlyAvailable,
            Double lat,
            Double lng,
            UUID eventId
    ) {
        com.ginogipsy.sanmartino.stands.domain.MenuKind domainKind = kind == null
                ? null
                : com.ginogipsy.sanmartino.stands.domain.MenuKind.valueOf(kind.name());
        List<StandSearchResult> body = service.searchStands(
                        q,
                        domainKind,
                        Boolean.TRUE.equals(onlyAvailable),
                        lat,
                        lng,
                        StandService.resolveEventId(eventId)
                )
                .stream()
                .map(mapper::toSearchResult)
                .toList();
        return Response.ok(body).build();
    }

    @Override
    public Response getStand(UUID id, UUID eventId) {
        StandEntity entity = service.findById(id, StandService.resolveEventId(eventId));
        return Response.ok(mapper.toDetail(entity)).build();
    }

    @Override
    @RolesAllowed({"ROLE_ADMIN", "ROLE_MEZZ", "ROLE_STAND_OWNER", "ROLE_OWNER"})
    public Response createStand(StandCreate standCreate) {
        StandEntity saved = service.create(mapper.fromCreate(standCreate));
        return Response.created(URI.create("/v1/stands/" + saved.getId()))
                .entity(mapper.toDetail(saved))
                .build();
    }

    @Override
    @RolesAllowed({"ROLE_ADMIN", "ROLE_MEZZ", "ROLE_STAND_OWNER", "ROLE_OWNER"})
    public Response updateStand(UUID id, StandUpdate standUpdate, UUID eventId) {
        StandEntity saved = service.update(id, mapper.fromUpdate(standUpdate), eventId);
        return Response.ok(mapper.toDetail(saved)).build();
    }

    @Override
    @RolesAllowed({"ROLE_ADMIN", "ROLE_MEZZ", "ROLE_STAND_OWNER", "ROLE_OWNER"})
    public Response upsertStandEditionParticipation(UUID id, UUID eventId, StandUpdate standUpdate) {
        StandEntity saved = service.upsertEditionParticipation(id, eventId, mapper.fromUpdate(standUpdate));
        return Response.ok(mapper.toDetail(saved)).build();
    }

    @Override
    @RolesAllowed({"ROLE_ADMIN", "ROLE_MEZZ", "ROLE_STAND_OWNER", "ROLE_OWNER"})
    public Response deleteStandEditionParticipation(UUID id, UUID eventId) {
        service.deleteEditionParticipation(id, eventId);
        return Response.noContent().build();
    }

    @Override
    @RolesAllowed({"ROLE_ADMIN", "ROLE_MEZZ", "ROLE_STAND_OWNER", "ROLE_OWNER"})
    public Response deleteStand(UUID id) {
        service.delete(id);
        return Response.noContent().build();
    }
}
