package com.ginogipsy.sanmartino.stands.domain;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import io.quarkus.panache.common.Sort;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.*;

@ApplicationScoped
public class FestivalReviewRepository implements PanacheRepositoryBase<FestivalReviewEntity, UUID> {

    public List<FestivalReviewEntity> findFiltered(
            ReviewTargetType targetType,
            UUID targetId,
            ReviewStatus status
    ) {
        List<String> clauses = new ArrayList<>(3);
        Map<String, Object> params = new HashMap<>(3);

        if (targetType != null) {
            clauses.add("targetType = :targetType");
            params.put("targetType", targetType);
        }
        if (targetId != null) {
            clauses.add("targetId = :targetId");
            params.put("targetId", targetId);
        }
        if (status != null) {
            clauses.add("status = :status");
            params.put("status", status);
        }

        Sort sort = Sort.by("createdAt", Sort.Direction.Descending);
        if (clauses.isEmpty()) {
            return listAll(sort);
        }
        return list(String.join(" AND ", clauses), sort, params);
    }

    public List<FestivalReviewEntity> findFilteredByTargetIds(
            ReviewTargetType targetType,
            Collection<UUID> targetIds,
            ReviewStatus status
    ) {
        if (targetIds == null || targetIds.isEmpty()) {
            return List.of();
        }
        StringBuilder hql = new StringBuilder("targetType = :targetType AND targetId IN :targetIds");
        Map<String, Object> params = new HashMap<>(3);
        params.put("targetType", targetType);
        params.put("targetIds", targetIds);

        if (status != null) {
            hql.append(" AND status = :status");
            params.put("status", status);
        }

        return list(hql.toString(), Sort.by("createdAt", Sort.Direction.Descending), params);
    }

    public List<TargetRatingAggregation> findApprovedMenuItemRatings() {
        return getEntityManager()
                .createQuery("""
                        SELECT new com.ginogipsy.sanmartino.stands.domain.FestivalReviewRepository$TargetRatingAggregation(
                            r.targetId,
                            AVG(r.rating),
                            COUNT(r)
                        )
                        FROM FestivalReviewEntity r
                        WHERE r.status = :status
                          AND r.targetType = :targetType
                        GROUP BY r.targetId
                        """, TargetRatingAggregation.class)
                .setParameter("status", ReviewStatus.APPROVED)
                .setParameter("targetType", ReviewTargetType.MENU_ITEM)
                .getResultList();
    }

    /**
     * Proiezione immutabile build-time (Java 25 record) senza proxy dinamici a runtime.
     */
    public record TargetRatingAggregation(UUID targetId, Double avgRating, long reviewCount) {

        public double avgRatingOrZero() {
            return avgRating != null ? avgRating : 0.0;
        }
    }
}
