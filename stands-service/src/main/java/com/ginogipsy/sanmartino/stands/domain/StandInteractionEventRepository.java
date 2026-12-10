package com.ginogipsy.sanmartino.stands.domain;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class StandInteractionEventRepository implements PanacheRepositoryBase<StandInteractionEventEntity, UUID> {

    public List<MenuItemClickAggregation> findTopClickedMenuItems(int limit) {
        return getEntityManager()
                .createQuery("""
                        SELECT new com.ginogipsy.sanmartino.stands.domain.StandInteractionEventRepository$MenuItemClickAggregation(
                            e.menuItemId,
                            COUNT(e)
                        )
                        FROM StandInteractionEventEntity e
                        WHERE e.menuItemId IS NOT NULL
                          AND e.interactionType = :interactionType
                        GROUP BY e.menuItemId
                        ORDER BY COUNT(e) DESC
                        """, MenuItemClickAggregation.class)
                .setParameter("interactionType", StandInteractionType.MENU_ITEM_CLICK)
                .setMaxResults(Math.max(1, limit))
                .getResultList();
    }

    public List<MenuItemClickAggregation> findAllMenuItemClickCounts() {
        return getEntityManager()
                .createQuery("""
                        SELECT new com.ginogipsy.sanmartino.stands.domain.StandInteractionEventRepository$MenuItemClickAggregation(
                            e.menuItemId,
                            COUNT(e)
                        )
                        FROM StandInteractionEventEntity e
                        WHERE e.menuItemId IS NOT NULL
                          AND e.interactionType = :interactionType
                        GROUP BY e.menuItemId
                        """, MenuItemClickAggregation.class)
                .setParameter("interactionType", StandInteractionType.MENU_ITEM_CLICK)
                .getResultList();
    }

    public List<StandClickAggregation> findTopClickedStands(int limit) {
        return getEntityManager()
                .createQuery("""
                        SELECT new com.ginogipsy.sanmartino.stands.domain.StandInteractionEventRepository$StandClickAggregation(
                            e.standId,
                            COUNT(e)
                        )
                        FROM StandInteractionEventEntity e
                        GROUP BY e.standId
                        ORDER BY COUNT(e) DESC
                        """, StandClickAggregation.class)
                .setMaxResults(Math.max(1, limit))
                .getResultList();
    }

    public record MenuItemClickAggregation(UUID menuItemId, long clickCount) {
    }

    public record StandClickAggregation(UUID standId, long interactionCount) {
    }
}
