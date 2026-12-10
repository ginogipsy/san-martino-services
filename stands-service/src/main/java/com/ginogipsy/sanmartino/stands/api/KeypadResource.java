package com.ginogipsy.sanmartino.stands.api;

import com.ginogipsy.sanmartino.observability.Logged;
import com.ginogipsy.sanmartino.stands.api.generated.KeypadApi;
import com.ginogipsy.sanmartino.stands.api.generated.model.*;
import com.ginogipsy.sanmartino.stands.service.StandKeypadService;
import io.quarkus.security.Authenticated;
import io.smallrye.common.annotation.RunOnVirtualThread;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Response;

import java.util.List;
import java.util.UUID;

@Logged
@Path("/v1/stands")
@ApplicationScoped
@RunOnVirtualThread
public class KeypadResource implements KeypadApi {

    private final StandKeypadService keypadService;
    private final StandMapper mapper;

    @Inject
    public KeypadResource(StandKeypadService keypadService, StandMapper mapper) {
        this.keypadService = keypadService;
        this.mapper = mapper;
    }

    @Override
    @Authenticated
    public Response listAccessibleKeypadStands() {
        List<AccessibleKeypadStand> body = keypadService.listAccessibleStands().stream()
                .map(mapper::toAccessibleKeypadStand)
                .toList();
        return Response.ok(body).build();
    }

    @Override
    public Response getStandKeypadState(UUID id, KeypadStationRole station, String xDeviceToken) {
        com.ginogipsy.sanmartino.stands.domain.KeypadStationRole domainStation = station == null
                ? null
                : com.ginogipsy.sanmartino.stands.domain.KeypadStationRole.valueOf(station.name());
        StandKeypadService.KeypadStateView state = keypadService.getKeypadState(id, domainStation, xDeviceToken);
        return Response.ok(mapper.toStandKeypadState(state)).build();
    }

    @Override
    @Authenticated
    public Response updateStandKeypadSlots(UUID id, StandKeypadSlotsUpdate standKeypadSlotsUpdate) {
        List<StandKeypadService.SlotAssignmentInput> inputs = standKeypadSlotsUpdate.getSlots() == null
                ? List.of()
                : standKeypadSlotsUpdate.getSlots().stream()
                .map(s -> new StandKeypadService.SlotAssignmentInput(s.getSlotNumber(), s.getMenuItemId()))
                .toList();
        boolean regenerateToken = Boolean.TRUE.equals(standKeypadSlotsUpdate.getRegenerateDeviceToken());
        StandKeypadService.KeypadStateView state = keypadService.updateSlots(id, inputs, regenerateToken);
        return Response.ok(mapper.toStandKeypadState(state)).build();
    }

    @Override
    @Authenticated
    public Response addStandStaffPermission(UUID id, StandStaffPermissionCreate standStaffPermissionCreate) {
        com.ginogipsy.sanmartino.stands.domain.StandStaffRole role =
                com.ginogipsy.sanmartino.stands.domain.StandStaffRole.valueOf(
                        standStaffPermissionCreate.getPermission().name()
                );
        StandKeypadService.KeypadStateView state = keypadService.addStaffPermission(
                id,
                standStaffPermissionCreate.getUsername(),
                role
        );
        return Response.ok(mapper.toStandKeypadState(state)).build();
    }

    @Override
    @Authenticated
    public Response deleteStandStaffPermission(UUID id, UUID permissionId) {
        StandKeypadService.KeypadStateView state = keypadService.deleteStaffPermission(id, permissionId);
        return Response.ok(mapper.toStandKeypadState(state)).build();
    }

    @Override
    public Response createStandKeypadOrder(
            UUID id,
            StandKeypadOrderCreate standKeypadOrderCreate,
            String xDeviceToken
    ) {
        List<StandKeypadService.OrderItemInput> items = standKeypadOrderCreate.getItems() == null
                ? List.of()
                : standKeypadOrderCreate.getItems().stream()
                .map(i -> new StandKeypadService.OrderItemInput(i.getSlotNumber(), i.getQuantity()))
                .toList();
        StandKeypadService.KeypadStateView state = keypadService.createOrder(id, items, xDeviceToken);
        return Response.status(Response.Status.CREATED)
                .entity(mapper.toStandKeypadState(state))
                .build();
    }

    @Override
    public Response pressKitchenKeypadSlot(
            UUID id,
            StandKeypadSlotPress standKeypadSlotPress,
            String xDeviceToken
    ) {
        int qty = standKeypadSlotPress.getQuantity() != null ? standKeypadSlotPress.getQuantity() : 1;
        StandKeypadService.KeypadStateView state = keypadService.pressKitchenSlot(
                id,
                standKeypadSlotPress.getSlotNumber(),
                qty,
                xDeviceToken
        );
        return Response.ok(mapper.toStandKeypadState(state)).build();
    }

    @Override
    public Response pressDeliveryKeypadSlot(
            UUID id,
            StandKeypadSlotPress standKeypadSlotPress,
            String xDeviceToken
    ) {
        int qty = standKeypadSlotPress.getQuantity() != null ? standKeypadSlotPress.getQuantity() : 1;
        StandKeypadService.KeypadStateView state = keypadService.pressDeliverySlot(
                id,
                standKeypadSlotPress.getSlotNumber(),
                qty,
                xDeviceToken
        );
        return Response.ok(mapper.toStandKeypadState(state)).build();
    }

    @Override
    @Authenticated
    public Response resetStandKeypadCounter(UUID id) {
        StandKeypadService.KeypadStateView state = keypadService.resetOrderCounter(id);
        return Response.ok(mapper.toStandKeypadState(state)).build();
    }

    @Override
    @Authenticated
    public Response cancelStandKeypadOrder(UUID id, UUID orderId) {
        StandKeypadService.KeypadStateView state = keypadService.cancelOrder(id, orderId);
        return Response.ok(mapper.toStandKeypadState(state)).build();
    }

    @Override
    @Authenticated
    public Response completeStandKeypadOrder(UUID id, UUID orderId) {
        StandKeypadService.KeypadStateView state = keypadService.completeOrder(id, orderId);
        return Response.ok(mapper.toStandKeypadState(state)).build();
    }
}
