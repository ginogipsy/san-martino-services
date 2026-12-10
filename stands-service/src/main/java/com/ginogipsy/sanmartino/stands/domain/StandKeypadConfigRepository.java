package com.ginogipsy.sanmartino.stands.domain;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.LockModeType;

import java.sql.Timestamp;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
public class StandKeypadConfigRepository implements PanacheRepositoryBase<StandKeypadConfigEntity, UUID> {

    /**
     * Acquisisce un lock pessimistico a livello di singola cantina ({@code SELECT ... FOR UPDATE})
     * per serializzare l'emissione del numero progressivo d'ordine, il decremento delle porzioni
     * disponibili e l'avanzamento cucina/consegna tra Virtual Thread concorrenti (ESP32 + Web),
     * senza alcuna contesa tra cantine diverse.
     */
    public Optional<StandKeypadConfigEntity> findByIdForUpdate(UUID standId) {
        return findByIdOptional(standId, LockModeType.PESSIMISTIC_WRITE);
    }

    /**
     * Inserisce in modo atomico e idempotente la configurazione iniziale della pulsantiera
     * ({@code ON CONFLICT (stand_id) DO NOTHING}) evitando race condition al primo bootstrap.
     */
    public boolean insertIfAbsent(StandKeypadConfigEntity entity) {
        int inserted = getEntityManager()
                .createNativeQuery("""
                        INSERT INTO stand_keypad_configs (stand_id, device_token, next_order_number, updated_at)
                        VALUES (:standId, :deviceToken, :nextOrderNumber, :updatedAt)
                        ON CONFLICT (stand_id) DO NOTHING
                        """)
                .setParameter("standId", entity.getStandId())
                .setParameter("deviceToken", entity.getDeviceToken())
                .setParameter("nextOrderNumber", entity.getNextOrderNumber())
                .setParameter("updatedAt", Timestamp.from(entity.getUpdatedAt()))
                .executeUpdate();
        return inserted > 0;
    }
}
