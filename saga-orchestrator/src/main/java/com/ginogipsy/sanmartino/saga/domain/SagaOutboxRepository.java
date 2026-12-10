package com.ginogipsy.sanmartino.saga.domain;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class SagaOutboxRepository implements PanacheRepositoryBase<SagaOutboxEventEntity, UUID> {

    /**
     * Acquisisce un batch di eventi {@code PENDING} con {@code FOR UPDATE SKIP LOCKED}:
     * in presenza di piu' repliche Kubernetes (es. 2 pod in {@code overlays/cloud}), ogni replica
     * elabora partizioni disgiunte della coda senza contesa su lock e senza doppie pubblicazioni concorrenti.
     */
    @SuppressWarnings("unchecked")
    public List<SagaOutboxEventEntity> claimPendingBatch(int batchSize) {
        return getEntityManager()
                .createNativeQuery(
                        """
                                SELECT *
                                FROM saga_outbox_events
                                WHERE status = 'PENDING'
                                ORDER BY created_at ASC
                                LIMIT :batchSize
                                FOR UPDATE SKIP LOCKED
                                """,
                        SagaOutboxEventEntity.class
                )
                .setParameter("batchSize", batchSize)
                .getResultList();
    }

    public long countPending() {
        return count("status", OutboxStatus.PENDING);
    }
}
