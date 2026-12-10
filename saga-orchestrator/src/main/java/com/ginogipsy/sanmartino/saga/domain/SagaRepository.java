package com.ginogipsy.sanmartino.saga.domain;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import io.quarkus.panache.common.Sort;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class SagaRepository implements PanacheRepositoryBase<SagaInstanceEntity, UUID> {

    public List<SagaInstanceEntity> findAllOrderedByStartedAtDesc() {
        return listAll(Sort.by("startedAt", Sort.Direction.Descending));
    }
}
