package com.ginogipsy.sanmartino.stands.domain;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import io.quarkus.panache.common.Page;
import io.quarkus.panache.common.Sort;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class StandOrderRepository implements PanacheRepositoryBase<StandOrderEntity, UUID> {

    public List<StandOrderEntity> findAllByStandIdAndStatusInOrderByOrderNumberAsc(
            UUID standId,
            Collection<StandOrderStatus> statuses
    ) {
        if (statuses == null || statuses.isEmpty()) {
            return List.of();
        }
        return list(
                "standId = ?1 AND status IN ?2",
                Sort.by("orderNumber", Sort.Direction.Ascending),
                standId,
                statuses
        );
    }

    public List<StandOrderEntity> findTop10ByStandIdAndStatusOrderByOrderNumberDesc(
            UUID standId,
            StandOrderStatus status
    ) {
        return find(
                "standId = ?1 AND status = ?2",
                Sort.by("orderNumber", Sort.Direction.Descending),
                standId,
                status
        ).page(Page.ofSize(10)).list();
    }

    public List<StandOrderEntity> findAllByStatusIn(Collection<StandOrderStatus> statuses) {
        if (statuses == null || statuses.isEmpty()) {
            return List.of();
        }
        return list("status IN ?1", statuses);
    }
}
