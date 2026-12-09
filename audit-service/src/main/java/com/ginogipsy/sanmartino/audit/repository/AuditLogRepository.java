package com.ginogipsy.sanmartino.audit.repository;

import com.ginogipsy.sanmartino.audit.entity.AuditLogEntity;
import io.quarkus.hibernate.orm.panache.PanacheQuery;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import io.quarkus.panache.common.Page;
import io.quarkus.panache.common.Sort;
import jakarta.enterprise.context.ApplicationScoped;
import org.hibernate.type.StandardBasicTypes;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Repository Panache (<i>Repository Pattern</i>) per {@link AuditLogEntity}.
 *
 * <p>Sostituisce {@code JpaRepository} + {@code JpaSpecificationExecutor} eliminando la generazione
 * di proxy dinamici JDK e il metamodello reflection JPA Criteria a runtime a favore di query HQL
 * parametrizzate compilate da Hibernate 7.4 e upsert atomico PostgreSQL per idempotenza concorrente.
 */
@ApplicationScoped
public class AuditLogRepository implements PanacheRepositoryBase<AuditLogEntity, String> {

    private static final String INSERT_IF_ABSENT_SQL = """
            INSERT INTO audit_logs (
                id, service_id, action, user_id, username,
                resource_id, description, correlation_id, timestamp, metadata
            ) VALUES (
                :id, :serviceId, :action, :userId, :username,
                :resourceId, :description, :correlationId, :timestamp, CAST(:metadataJson AS jsonb)
            )
            ON CONFLICT (id) DO NOTHING
            """;

    /**
     * Inserisce un audit log in modo atomico (1 solo round-trip SQL) ignorando eventuali duplicati
     * in caso di riconsegna Kafka <i>At-Least-Once</i> o processamento concorrente su Virtual Threads.
     *
     * @return {@code true} se la riga e' stata inserita, {@code false} se {@code id} esisteva gia'
     */
    public boolean insertIfAbsent(AuditLogEntity entity, String metadataJson) {
        int inserted = getSession()
                .createNativeMutationQuery(INSERT_IF_ABSENT_SQL)
                .setParameter("id", entity.getId(), StandardBasicTypes.STRING)
                .setParameter("serviceId", entity.getServiceId(), StandardBasicTypes.STRING)
                .setParameter("action", entity.getAction(), StandardBasicTypes.STRING)
                .setParameter("userId", entity.getUserId(), StandardBasicTypes.STRING)
                .setParameter("username", entity.getUsername(), StandardBasicTypes.STRING)
                .setParameter("resourceId", entity.getResourceId(), StandardBasicTypes.STRING)
                .setParameter("description", entity.getDescription(), StandardBasicTypes.STRING)
                .setParameter("correlationId", entity.getCorrelationId(), StandardBasicTypes.STRING)
                .setParameter("timestamp", entity.getTimestamp(), StandardBasicTypes.INSTANT)
                .setParameter("metadataJson", metadataJson, StandardBasicTypes.STRING)
                .executeUpdate();
        return inserted > 0;
    }

    public PanacheQuery<AuditLogEntity> search(
            String serviceId,
            String action,
            String userId,
            String resourceId,
            Instant from,
            Instant to,
            Sort sort,
            Page page
    ) {
        List<String> clauses = new ArrayList<>();
        Map<String, Object> params = new HashMap<>();

        if (serviceId != null && !serviceId.isBlank()) {
            clauses.add("serviceId = :serviceId");
            params.put("serviceId", serviceId.trim());
        }
        if (action != null && !action.isBlank()) {
            clauses.add("action = :action");
            params.put("action", action.trim());
        }
        if (userId != null && !userId.isBlank()) {
            clauses.add("userId = :userId");
            params.put("userId", userId.trim());
        }
        if (resourceId != null && !resourceId.isBlank()) {
            clauses.add("resourceId = :resourceId");
            params.put("resourceId", resourceId.trim());
        }
        if (from != null) {
            clauses.add("timestamp >= :fromTs");
            params.put("fromTs", from);
        }
        if (to != null) {
            clauses.add("timestamp <= :toTs");
            params.put("toTs", to);
        }

        PanacheQuery<AuditLogEntity> query = clauses.isEmpty()
                ? findAll(sort)
                : find(String.join(" and ", clauses), sort, params);

        return query.page(page);
    }
}
