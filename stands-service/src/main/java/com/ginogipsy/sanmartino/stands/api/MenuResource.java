package com.ginogipsy.sanmartino.stands.api;

import com.ginogipsy.sanmartino.observability.Logged;
import com.ginogipsy.sanmartino.stands.api.generated.MenuApi;
import com.ginogipsy.sanmartino.stands.api.generated.model.MenuItem;
import com.ginogipsy.sanmartino.stands.api.generated.model.MenuItemCreate;
import com.ginogipsy.sanmartino.stands.api.generated.model.MenuItemUpdate;
import com.ginogipsy.sanmartino.stands.api.generated.model.MenuKind;
import com.ginogipsy.sanmartino.stands.domain.MenuItemEntity;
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
@Path("/v1/stands/{id}/menu-items")
@ApplicationScoped
@RunOnVirtualThread
public class MenuResource implements MenuApi {

    private final StandService service;
    private final StandMapper mapper;

    @Inject
    public MenuResource(StandService service, StandMapper mapper) {
        this.service = service;
        this.mapper = mapper;
    }

    @Override
    public Response listMenuItems(UUID id, MenuKind kind, UUID eventId, Boolean allEditions) {
        com.ginogipsy.sanmartino.stands.domain.MenuKind domainKind = kind == null
                ? null
                : com.ginogipsy.sanmartino.stands.domain.MenuKind.valueOf(kind.name());
        List<MenuItem> items = service.listMenuItems(
                        id,
                        domainKind,
                        StandService.resolveEventId(eventId),
                        Boolean.TRUE.equals(allEditions)
                )
                .stream()
                .map(mapper::toMenuItem)
                .toList();
        return Response.ok(items).build();
    }

    @Override
    @RolesAllowed({"ROLE_ADMIN", "ROLE_MEZZ", "ROLE_STAND_OWNER", "ROLE_OWNER"})
    public Response addMenuItem(UUID id, MenuItemCreate menuItemCreate, UUID eventId) {
        MenuItemEntity saved = service.addMenuItem(id, mapper.fromMenuItemCreate(menuItemCreate), eventId);
        return Response.created(URI.create("/v1/stands/" + id + "/menu-items/" + saved.getId()))
                .entity(mapper.toMenuItem(saved))
                .build();
    }

    @Override
    @RolesAllowed({"ROLE_ADMIN", "ROLE_MEZZ", "ROLE_STAND_OWNER", "ROLE_OWNER"})
    public Response updateMenuItem(UUID id, UUID itemId, MenuItemUpdate menuItemUpdate) {
        MenuItemEntity saved = service.updateMenuItem(id, itemId, mapper.fromMenuItemUpdate(menuItemUpdate));
        return Response.ok(mapper.toMenuItem(saved)).build();
    }

    @Override
    @RolesAllowed({"ROLE_ADMIN", "ROLE_MEZZ", "ROLE_STAND_OWNER", "ROLE_OWNER"})
    public Response deleteMenuItem(UUID id, UUID itemId) {
        service.deleteMenuItem(id, itemId);
        return Response.noContent().build();
    }
}
