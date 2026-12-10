package com.ginogipsy.sanmartino.stands.api;

import com.ginogipsy.sanmartino.observability.Logged;
import com.ginogipsy.sanmartino.stands.api.generated.FavoritesApi;
import com.ginogipsy.sanmartino.stands.service.StandService;
import io.quarkus.security.Authenticated;
import io.smallrye.common.annotation.RunOnVirtualThread;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Response;

import java.util.UUID;

@Logged
@Authenticated
@Path("/v1/stands/favorites")
@ApplicationScoped
@RunOnVirtualThread
public class FavoritesResource implements FavoritesApi {

    private final StandService service;

    @Inject
    public FavoritesResource(StandService service) {
        this.service = service;
    }

    @Override
    public Response listFavoriteStandIds() {
        return Response.ok(service.listFavoriteStandIds()).build();
    }

    @Override
    public Response addFavoriteStand(UUID standId) {
        service.addFavoriteStand(standId);
        return Response.noContent().build();
    }

    @Override
    public Response removeFavoriteStand(UUID standId) {
        service.removeFavoriteStand(standId);
        return Response.noContent().build();
    }
}
