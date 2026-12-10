package com.ginogipsy.sanmartino.stands.domain;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import io.quarkus.panache.common.Sort;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class StandRepository implements PanacheRepositoryBase<StandEntity, UUID> {

    public List<StandEntity> findAllByOrderByNumberAsc() {
        return listAll(Sort.by("number", Sort.Direction.Ascending));
    }

    public boolean existsById(UUID id) {
        return id != null && count("id", id) > 0;
    }
}
