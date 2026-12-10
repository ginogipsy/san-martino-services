package com.ginogipsy.sanmartino.saga.service;

import com.ginogipsy.sanmartino.observability.Logged;
import com.ginogipsy.sanmartino.saga.domain.SagaInstanceEntity;
import com.ginogipsy.sanmartino.saga.domain.SagaRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import org.hibernate.Hibernate;

import java.util.List;
import java.util.UUID;

@Logged
@ApplicationScoped
public class SagaQueryService {

    private final SagaRepository repository;

    public SagaQueryService(SagaRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public SagaInstanceEntity findById(UUID id) {
        SagaInstanceEntity saga = repository.findByIdOptional(id)
                .orElseThrow(() -> new SagaNotFoundException(id));
        Hibernate.initialize(saga.getSteps());
        Hibernate.initialize(saga.getParticipations());
        return saga;
    }

    @Transactional
    public List<SagaInstanceEntity> findAll() {
        List<SagaInstanceEntity> sagas = repository.findAllOrderedByStartedAtDesc();
        sagas.forEach(saga -> {
            Hibernate.initialize(saga.getSteps());
            Hibernate.initialize(saga.getParticipations());
        });
        return sagas;
    }
}
