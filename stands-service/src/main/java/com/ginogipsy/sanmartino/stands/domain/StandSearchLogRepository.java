package com.ginogipsy.sanmartino.stands.domain;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class StandSearchLogRepository implements PanacheRepositoryBase<StandSearchLogEntity, UUID> {

    public List<SearchQueryAggregation> findTopSearchedQueries(int limit) {
        return getEntityManager()
                .createQuery("""
                        SELECT new com.ginogipsy.sanmartino.stands.domain.StandSearchLogRepository$SearchQueryAggregation(
                            s.normalizedQuery,
                            COUNT(s),
                            AVG(s.resultsCount),
                            MAX(s.createdAt)
                        )
                        FROM StandSearchLogEntity s
                        GROUP BY s.normalizedQuery
                        ORDER BY COUNT(s) DESC, MAX(s.createdAt) DESC
                        """, SearchQueryAggregation.class)
                .setMaxResults(Math.max(1, limit))
                .getResultList();
    }

    public List<SearchQueryAggregation> findTopZeroResultQueries(int limit) {
        return getEntityManager()
                .createQuery("""
                        SELECT new com.ginogipsy.sanmartino.stands.domain.StandSearchLogRepository$SearchQueryAggregation(
                            s.normalizedQuery,
                            COUNT(s),
                            0.0,
                            MAX(s.createdAt)
                        )
                        FROM StandSearchLogEntity s
                        WHERE s.resultsCount = 0
                        GROUP BY s.normalizedQuery
                        ORDER BY COUNT(s) DESC, MAX(s.createdAt) DESC
                        """, SearchQueryAggregation.class)
                .setMaxResults(Math.max(1, limit))
                .getResultList();
    }

    public record SearchQueryAggregation(
            String query,
            long searchCount,
            Double avgResultsCount,
            Instant lastSearchedAt
    ) {
        public double avgResultsCountOrZero() {
            return avgResultsCount != null ? avgResultsCount : 0.0;
        }
    }
}
