package com.ginogipsy.sanmartino.stands.api;

import com.ginogipsy.sanmartino.observability.Logged;
import com.ginogipsy.sanmartino.stands.api.generated.OwnersApi;
import com.ginogipsy.sanmartino.stands.api.generated.model.Owner;
import com.ginogipsy.sanmartino.stands.api.generated.model.OwnerCreate;
import com.ginogipsy.sanmartino.stands.domain.StandOwnerEntity;
import com.ginogipsy.sanmartino.stands.service.StandService;
import io.smallrye.common.annotation.RunOnVirtualThread;
import jakarta.annotation.security.RolesAllowed;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Response;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@Logged
@Path("/v1/stands/{id}/owners")
@ApplicationScoped
@RunOnVirtualThread
public class OwnersResource implements OwnersApi {

    private final StandService service;
    private final StandMapper mapper;

    @Inject
    public OwnersResource(StandService service, StandMapper mapper) {
        this.service = service;
        this.mapper = mapper;
    }

    @Override
    public Response listOwners(UUID id) {
        List<Owner> owners = service.listOwners(id).stream()
                .map(mapper::toOwner)
                .toList();
        return Response.ok(owners).build();
    }

    @Override
    @RolesAllowed({"ROLE_ADMIN", "ROLE_MEZZ", "ROLE_STAND_OWNER", "ROLE_OWNER"})
    public Response addOwner(UUID id, OwnerCreate ownerCreate) {
        StandOwnerEntity saved = service.addOwner(id, mapper.fromOwnerCreate(ownerCreate));
        return Response.created(URI.create("/v1/stands/" + id + "/owners/" + saved.getId()))
                .entity(mapper.toOwner(saved))
                .build();
    }

    @Override
    @RolesAllowed({"ROLE_ADMIN", "ROLE_MEZZ", "ROLE_STAND_OWNER", "ROLE_OWNER"})
    public Response deleteOwner(UUID id, UUID ownerId) {
        service.deleteOwner(id, ownerId);
        return Response.noContent().build();
    }
}
