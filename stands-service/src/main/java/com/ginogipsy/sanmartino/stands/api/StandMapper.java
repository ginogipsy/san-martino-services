package com.ginogipsy.sanmartino.stands.api;

import com.ginogipsy.sanmartino.stands.api.generated.model.*;
import com.ginogipsy.sanmartino.stands.api.generated.model.DeliveryLedState;
import com.ginogipsy.sanmartino.stands.api.generated.model.MenuKind;
import com.ginogipsy.sanmartino.stands.api.generated.model.OwnerRole;
import com.ginogipsy.sanmartino.stands.api.generated.model.ReviewStatus;
import com.ginogipsy.sanmartino.stands.api.generated.model.ReviewTargetType;
import com.ginogipsy.sanmartino.stands.api.generated.model.StandOrderStatus;
import com.ginogipsy.sanmartino.stands.api.generated.model.StandStaffRole;
import com.ginogipsy.sanmartino.stands.domain.*;
import com.ginogipsy.sanmartino.stands.service.StandKeypadService;
import com.ginogipsy.sanmartino.stands.service.StandService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

@ApplicationScoped
public class StandMapper {

    private final StandKeypadService keypadService;

    public StandMapper() {
        this(null);
    }

    @Inject
    public StandMapper(StandKeypadService keypadService) {
        this.keypadService = keypadService;
    }

    private static OffsetDateTime toOffsetDateTime(Instant instant) {
        return instant != null ? OffsetDateTime.ofInstant(instant, ZoneOffset.UTC) : null;
    }

    public StandEntity fromCreate(StandCreate dto) {
        StandEntity entity = new StandEntity(
                null,
                dto.getNumber(),
                dto.getName(),
                dto.getDescription().getIt(),
                dto.getDescription().getEn(),
                dto.getFirstParticipationYear(),
                dto.getLatitude(),
                dto.getLongitude()
        );
        if (dto.getEventId() != null) {
            entity.setActiveEventId(dto.getEventId());
        }
        return entity;
    }

    public StandEntity fromUpdate(StandUpdate dto) {
        StandEntity entity = new StandEntity(
                null,
                dto.getNumber(),
                dto.getName(),
                dto.getDescription().getIt(),
                dto.getDescription().getEn(),
                dto.getFirstParticipationYear(),
                dto.getLatitude(),
                dto.getLongitude()
        );
        if (dto.getEventId() != null) {
            entity.setActiveEventId(dto.getEventId());
        }
        return entity;
    }

    public StandSummary toSummary(StandEntity entity) {
        StandKeypadService.StandQueueSnapshot snap = resolveQueueSnapshot(entity.getId());
        return toSummary(entity, snap);
    }

    public StandSummary toSummary(StandEntity entity, StandKeypadService.StandQueueSnapshot snap) {
        StandSummary dto = new StandSummary()
                .id(entity.getId())
                .number(entity.getNumber())
                .name(entity.getName())
                .description(new LocalizedText().it(entity.getDescriptionIt()).en(entity.getDescriptionEn()))
                .firstParticipationYear(entity.getFirstParticipationYear())
                .latitude(entity.getLatitude())
                .longitude(entity.getLongitude())
                .eventId(entity.getActiveEventId())
                .participatingEventIds(extractParticipatingEventIds(entity));
        if (snap != null) {
            dto.setActiveOrdersCount(snap.activeOrdersCount());
            dto.setCurrentServingOrderNumber(snap.currentServingOrderNumber());
            dto.setEstimatedWaitMinutes(snap.estimatedWaitMinutes());
        }
        applyAuditing(entity, dto::setCreatedAt, dto::setUpdatedAt);
        return dto;
    }

    public StandDetail toDetail(StandEntity entity) {
        List<Owner> owners = entity.getOwners().stream().map(this::toOwner).toList();
        List<MenuItem> items = entity.getMenuItems().stream().map(this::toMenuItem).toList();
        StandDetail dto = new StandDetail()
                .id(entity.getId())
                .number(entity.getNumber())
                .name(entity.getName())
                .description(new LocalizedText().it(entity.getDescriptionIt()).en(entity.getDescriptionEn()))
                .firstParticipationYear(entity.getFirstParticipationYear())
                .latitude(entity.getLatitude())
                .longitude(entity.getLongitude())
                .owners(owners)
                .menuItems(items)
                .eventId(entity.getActiveEventId())
                .participatingEventIds(extractParticipatingEventIds(entity));
        StandKeypadService.StandQueueSnapshot snap = resolveQueueSnapshot(entity.getId());
        if (snap != null) {
            dto.setActiveOrdersCount(snap.activeOrdersCount());
            dto.setCurrentServingOrderNumber(snap.currentServingOrderNumber());
            dto.setEstimatedWaitMinutes(snap.estimatedWaitMinutes());
        }
        applyAuditing(entity, dto::setCreatedAt, dto::setUpdatedAt);
        return dto;
    }

    private List<UUID> extractParticipatingEventIds(StandEntity entity) {
        if (entity.getParticipations() == null || entity.getParticipations().isEmpty()) {
            return List.of(entity.getActiveEventId());
        }
        return entity.getParticipations().stream()
                .map(StandEventParticipationEntity::getEventId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
    }

    private StandKeypadService.StandQueueSnapshot resolveQueueSnapshot(UUID standId) {
        if (keypadService == null || standId == null) {
            return StandKeypadService.StandQueueSnapshot.EMPTY;
        }
        Map<UUID, StandKeypadService.StandQueueSnapshot> map = keypadService.loadQueueSnapshotsByStandId();
        return map.getOrDefault(standId, StandKeypadService.StandQueueSnapshot.EMPTY);
    }

    public AccessibleKeypadStand toAccessibleKeypadStand(StandKeypadService.AccessibleStandView view) {
        List<StandStaffRole> roles = view.permissions().stream()
                .map(r -> StandStaffRole.valueOf(r.name()))
                .toList();
        return new AccessibleKeypadStand()
                .standId(view.standId())
                .standNumber(view.standNumber())
                .standName(view.standName())
                .permissions(roles)
                .activeOrdersCount(view.activeOrdersCount())
                .currentServingOrderNumber(view.currentServingOrderNumber());
    }

    public StandKeypadState toStandKeypadState(StandKeypadService.KeypadStateView view) {
        List<StandStaffRole> userPermissions = view.userPermissions().stream()
                .map(r -> StandStaffRole.valueOf(r.name()))
                .toList();

        List<StandKeypadSlotView> slots = view.slots().stream()
                .map(s -> {
                    StandKeypadSlotView slotDto = new StandKeypadSlotView()
                            .slotNumber(s.slotNumber())
                            .availablePlates(s.availablePlates())
                            .pendingToCookCount(s.pendingToCookCount())
                            .currentDeliveryOrderRequiredCount(s.currentDeliveryOrderRequiredCount())
                            .currentDeliveryOrderCookedCount(s.currentDeliveryOrderCookedCount())
                            .currentDeliveryOrderDeliveredCount(s.currentDeliveryOrderDeliveredCount())
                            .kitchenLedOn(s.kitchenLedOn())
                            .deliveryLedState(DeliveryLedState.valueOf(s.deliveryLedState().name()))
                            .menuItemId(s.menuItemId())
                            .menuItemName(s.menuItemName());
                    if (s.kind() != null) {
                        slotDto.setKind(MenuKind.valueOf(s.kind().name()));
                    }
                    return slotDto;
                })
                .toList();

        List<StandOrderView> activeOrders = view.activeOrders().stream()
                .map(this::toStandOrderView)
                .toList();

        List<StandOrderView> recentDeliveredOrders = view.recentDeliveredOrders().stream()
                .map(this::toStandOrderView)
                .toList();

        List<StandStaffPermissionView> staffPermissions = view.staffPermissions().stream()
                .map(p -> new StandStaffPermissionView()
                        .id(p.id())
                        .standId(p.standId())
                        .username(p.username())
                        .permission(StandStaffRole.valueOf(p.permission().name()))
                        .grantedBy(p.grantedBy())
                        .createdAt(toOffsetDateTime(p.createdAt())))
                .toList();

        return new StandKeypadState()
                .standId(view.standId())
                .standNumber(view.standNumber())
                .standName(view.standName())
                .deviceToken(view.deviceToken())
                .nextOrderNumber(view.nextOrderNumber())
                .lastIssuedOrderNumber(view.lastIssuedOrderNumber())
                .oldestKitchenOrderNumber(view.oldestKitchenOrderNumber())
                .currentDeliveryOrderNumber(view.currentDeliveryOrderNumber())
                .lastDeliveredOrderNumber(view.lastDeliveredOrderNumber())
                .activeOrdersCount(view.activeOrdersCount())
                .totalPendingKitchenPortions(view.totalPendingKitchenPortions())
                .lastCashierSeenAt(toOffsetDateTime(view.lastCashierSeenAt()))
                .lastKitchenSeenAt(toOffsetDateTime(view.lastKitchenSeenAt()))
                .lastDeliverySeenAt(toOffsetDateTime(view.lastDeliverySeenAt()))
                .userPermissions(userPermissions)
                .slots(slots)
                .activeOrders(activeOrders)
                .recentDeliveredOrders(recentDeliveredOrders)
                .staffPermissions(staffPermissions);
    }

    private StandOrderView toStandOrderView(StandKeypadService.OrderView o) {
        List<StandOrderItemView> items = o.items().stream()
                .map(it -> new StandOrderItemView()
                        .id(it.id())
                        .slotNumber(it.slotNumber())
                        .menuItemId(it.menuItemId())
                        .menuItemName(it.menuItemName())
                        .kind(MenuKind.valueOf(it.kind().name()))
                        .orderedQuantity(it.orderedQuantity())
                        .cookedQuantity(it.cookedQuantity())
                        .deliveredQuantity(it.deliveredQuantity()))
                .toList();

        return new StandOrderView()
                .id(o.id())
                .standId(o.standId())
                .orderNumber(o.orderNumber())
                .status(StandOrderStatus.valueOf(o.status().name()))
                .createdBy(o.createdBy())
                .createdAt(toOffsetDateTime(o.createdAt()))
                .readyAt(toOffsetDateTime(o.readyAt()))
                .deliveredAt(toOffsetDateTime(o.deliveredAt()))
                .items(items);
    }

    public StandSearchResult toSearchResult(StandService.StandSearchHit hit) {
        List<MenuItem> matchedItems = hit.matchedItems().stream().map(this::toMenuItem).toList();
        return new StandSearchResult()
                .stand(toSummary(hit.stand()))
                .matchedItems(matchedItems)
                .score(hit.score());
    }

    public StandAnalyticsSummary toAnalyticsSummary(StandService.AnalyticsSummaryView view) {
        List<SearchQueryStat> topSearches = view.topSearchedQueries().stream()
                .map(this::toSearchQueryStat)
                .toList();
        List<SearchQueryStat> zeroResults = view.zeroResultQueries().stream()
                .map(this::toSearchQueryStat)
                .toList();
        List<MenuItemClickStat> topItems = view.topClickedMenuItems().stream()
                .map(it -> new MenuItemClickStat()
                        .menuItemId(it.menuItemId())
                        .menuItemName(it.menuItemName())
                        .kind(MenuKind.valueOf(it.kind().name()))
                        .standId(it.standId())
                        .standNumber(it.standNumber())
                        .standName(it.standName())
                        .clickCount(it.clickCount()))
                .toList();
        List<StandClickStat> topStands = view.topClickedStands().stream()
                .map(st -> new StandClickStat()
                        .standId(st.standId())
                        .standNumber(st.standNumber())
                        .standName(st.standName())
                        .interactionCount(st.interactionCount()))
                .toList();
        return new StandAnalyticsSummary()
                .totalSearches(view.totalSearches())
                .totalInteractions(view.totalInteractions())
                .topSearchedQueries(topSearches)
                .zeroResultQueries(zeroResults)
                .topClickedMenuItems(topItems)
                .topClickedStands(topStands);
    }

    private SearchQueryStat toSearchQueryStat(StandService.SearchQueryStatView stat) {
        return new SearchQueryStat()
                .query(stat.query())
                .searchCount(stat.searchCount())
                .avgResultsCount(stat.avgResultsCount())
                .lastSearchedAt(toOffsetDateTime(stat.lastSearchedAt()));
    }

    public FestivalReview toReview(FestivalReviewEntity entity) {
        return new FestivalReview()
                .id(entity.getId())
                .targetType(ReviewTargetType.valueOf(entity.getTargetType().name()))
                .targetId(entity.getTargetId())
                .standId(entity.getStandId())
                .targetName(entity.getTargetName())
                .authorUserId(entity.getAuthorUserId())
                .authorUsername(entity.getAuthorUsername())
                .rating(entity.getRating())
                .comment(entity.getComment())
                .status(ReviewStatus.valueOf(entity.getStatus().name()))
                .moderatedBy(entity.getModeratedBy())
                .moderationNote(entity.getModerationNote())
                .moderatedAt(toOffsetDateTime(entity.getModeratedAt()))
                .createdAt(toOffsetDateTime(entity.getCreatedAt()));
    }

    public MenuItemEntity fromMenuItemCreate(MenuItemCreate dto) {
        return new MenuItemEntity(
                null,
                dto.getEventId(),
                dto.getCanonicalItemId(),
                dto.getName(),
                dto.getDescription().getIt(),
                dto.getDescription().getEn(),
                dto.getAvailablePlates(),
                com.ginogipsy.sanmartino.stands.domain.MenuKind.valueOf(dto.getKind().name()),
                dto.getKeywords()
        );
    }

    public MenuItemEntity fromMenuItemUpdate(MenuItemUpdate dto) {
        return new MenuItemEntity(
                null,
                dto.getName(),
                dto.getDescription().getIt(),
                dto.getDescription().getEn(),
                dto.getAvailablePlates(),
                com.ginogipsy.sanmartino.stands.domain.MenuKind.valueOf(dto.getKind().name()),
                dto.getKeywords()
        );
    }

    public MenuItem toMenuItem(MenuItemEntity entity) {
        return new MenuItem()
                .id(entity.getId())
                .standId(entity.getStand().getId())
                .eventId(entity.getEventId())
                .canonicalItemId(entity.getCanonicalItemId())
                .name(entity.getName())
                .description(new LocalizedText().it(entity.getDescriptionIt()).en(entity.getDescriptionEn()))
                .availablePlates(entity.getAvailablePlates())
                .kind(MenuKind.valueOf(entity.getKind().name()))
                .keywords(entity.getKeywords());
    }

    public StandOwnerEntity fromOwnerCreate(OwnerCreate dto) {
        return new StandOwnerEntity(
                null,
                dto.getFirstName(),
                dto.getLastName(),
                dto.getEmail(),
                dto.getPhone(),
                com.ginogipsy.sanmartino.stands.domain.OwnerRole.valueOf(dto.getRole().name())
        );
    }

    public Owner toOwner(StandOwnerEntity entity) {
        return new Owner()
                .id(entity.getId())
                .standId(entity.getStand().getId())
                .firstName(entity.getFirstName())
                .lastName(entity.getLastName())
                .email(entity.getEmail())
                .phone(entity.getPhone())
                .role(OwnerRole.valueOf(entity.getRole().name()));
    }

    private void applyAuditing(
            StandEntity entity,
            Consumer<OffsetDateTime> setCreatedAt,
            Consumer<OffsetDateTime> setUpdatedAt
    ) {
        if (entity.getCreatedAt() != null) {
            setCreatedAt.accept(OffsetDateTime.ofInstant(entity.getCreatedAt(), ZoneOffset.UTC));
        }
        if (entity.getUpdatedAt() != null) {
            setUpdatedAt.accept(OffsetDateTime.ofInstant(entity.getUpdatedAt(), ZoneOffset.UTC));
        }
    }
}
