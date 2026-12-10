package com.ginogipsy.sanmartino.stands.domain;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import io.quarkus.panache.common.Sort;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
public class StandKeypadSlotRepository implements PanacheRepositoryBase<StandKeypadSlotEntity, UUID> {

    public List<StandKeypadSlotEntity> findAllByStandIdOrderBySlotNumberAsc(UUID standId) {
        return list("standId", Sort.by("slotNumber", Sort.Direction.Ascending), standId);
    }

    public Optional<StandKeypadSlotEntity> findByStandIdAndSlotNumber(UUID standId, int slotNumber) {
        return find("standId = ?1 AND slotNumber = ?2", standId, slotNumber).firstResultOptional();
    }
}
