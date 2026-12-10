package com.ginogipsy.sanmartino.saga.service;

import com.ginogipsy.sanmartino.saga.domain.*;
import com.ginogipsy.sanmartino.saga.event.SagaEvent;
import com.ginogipsy.sanmartino.saga.event.SagaEventPublisher;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import org.hibernate.Hibernate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Gestisce le transazioni PostgreSQL <b>brevi e atomiche</b> per ogni checkpoint della saga.
 *
 * <p>Separare i checkpoint DB dalle chiamate HTTP remote evita di trattenere connessioni JDBC
 * del pool Agroal durante l'I/O di rete verso {@code events-service} e {@code stands-service},
 * garantendo al contempo la persistenza immediata di {@code created_event_id} e la scrittura
 * atomica del <b>Transactional Outbox</b> ({@code saga_outbox_events}) nello stato terminale.
 */
@ApplicationScoped
public class SagaPersistenceService {

    static final String STEP_CREATE_EVENT = "createEvent";
    static final String STEP_VALIDATE_STANDS = "validateStands";
    static final String STEP_REGISTER_PARTICIPATIONS = "registerParticipations";

    private final SagaRepository sagaRepository;
    private final SagaEventPublisher eventPublisher;
    private final Clock clock;

    public SagaPersistenceService(
            SagaRepository sagaRepository,
            SagaEventPublisher eventPublisher,
            Clock clock
    ) {
        this.sagaRepository = sagaRepository;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
    }

    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public UUID startSaga(String sagaType) {
        Instant now = Instant.now(clock);
        SagaInstanceEntity saga = new SagaInstanceEntity(
                UUID.randomUUID(),
                sagaType,
                SagaStatus.STARTED,
                now
        );
        SagaStepEntity step1 = new SagaStepEntity(UUID.randomUUID(), STEP_CREATE_EVENT, 1, SagaStepStatus.PENDING);
        step1.setStartedAt(now);
        saga.addStep(step1);
        sagaRepository.persist(saga);
        return saga.getId();
    }

    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public SagaInstanceEntity markCreateEventFailed(UUID sagaId, String sagaType, String errorMessage) {
        Instant now = Instant.now(clock);
        SagaInstanceEntity saga = loadSaga(sagaId);
        findStep(saga, STEP_CREATE_EVENT).ifPresent(step -> {
            step.setStatus(SagaStepStatus.FAILED);
            step.setMessage(errorMessage);
            step.setFinishedAt(now);
        });
        String fullMessage = "createEvent failed: " + errorMessage;
        saga.setStatus(SagaStatus.FAILED);
        saga.setMessage(fullMessage);
        saga.setFinishedAt(now);

        eventPublisher.enqueueInCurrentTransaction(
                SagaEvent.compensated(sagaId, sagaType, null, fullMessage, now)
        );
        return hydrate(saga);
    }

    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public void markCreateEventCompletedAndStartValidation(UUID sagaId, UUID eventId) {
        Instant now = Instant.now(clock);
        SagaInstanceEntity saga = loadSaga(sagaId);
        saga.setCreatedEventId(eventId);
        findStep(saga, STEP_CREATE_EVENT).ifPresent(step -> {
            step.setStatus(SagaStepStatus.COMPLETED);
            step.setMessage("Created event " + eventId);
            step.setFinishedAt(now);
        });
        SagaStepEntity step2 = new SagaStepEntity(UUID.randomUUID(), STEP_VALIDATE_STANDS, 2, SagaStepStatus.PENDING);
        step2.setStartedAt(now);
        saga.addStep(step2);
    }

    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public void markValidateStandsFailedAndStartCompensation(UUID sagaId, String errorMessage) {
        Instant now = Instant.now(clock);
        SagaInstanceEntity saga = loadSaga(sagaId);
        findStep(saga, STEP_VALIDATE_STANDS).ifPresent(step -> {
            step.setStatus(SagaStepStatus.FAILED);
            step.setMessage(errorMessage);
            step.setFinishedAt(now);
        });
        saga.setStatus(SagaStatus.COMPENSATING);
    }

    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public SagaInstanceEntity completeStep2AndRegisterParticipations(
            UUID sagaId,
            String sagaType,
            UUID eventId,
            List<UUID> standIds
    ) {
        Instant now = Instant.now(clock);
        SagaInstanceEntity saga = loadSaga(sagaId);
        findStep(saga, STEP_VALIDATE_STANDS).ifPresent(step -> {
            step.setStatus(SagaStepStatus.COMPLETED);
            step.setMessage("Validated " + standIds.size() + " stands");
            step.setFinishedAt(now);
        });

        SagaStepEntity step3 = new SagaStepEntity(
                UUID.randomUUID(),
                STEP_REGISTER_PARTICIPATIONS,
                3,
                SagaStepStatus.COMPLETED
        );
        step3.setStartedAt(now);
        step3.setFinishedAt(now);
        step3.setMessage("Registered " + standIds.size() + " participations");
        saga.addStep(step3);

        for (UUID standId : standIds) {
            saga.addParticipation(new ParticipationEntity(UUID.randomUUID(), eventId, standId));
        }

        saga.setStatus(SagaStatus.COMPLETED);
        saga.setFinishedAt(now);

        eventPublisher.enqueueInCurrentTransaction(
                SagaEvent.completed(sagaId, sagaType, eventId, standIds, now)
        );
        return hydrate(saga);
    }

    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public void markRegisterParticipationsFailedAndStartCompensation(
            UUID sagaId,
            int validatedCount,
            String errorMessage
    ) {
        Instant now = Instant.now(clock);
        SagaInstanceEntity saga = loadSaga(sagaId);
        findStep(saga, STEP_VALIDATE_STANDS).ifPresent(step -> {
            step.setStatus(SagaStepStatus.COMPLETED);
            step.setMessage("Validated " + validatedCount + " stands");
            step.setFinishedAt(now);
        });
        SagaStepEntity step3 = new SagaStepEntity(
                UUID.randomUUID(),
                STEP_REGISTER_PARTICIPATIONS,
                3,
                SagaStepStatus.FAILED
        );
        step3.setStartedAt(now);
        step3.setFinishedAt(now);
        step3.setMessage(errorMessage);
        saga.addStep(step3);
        saga.getParticipations().clear();
        saga.setStatus(SagaStatus.COMPENSATING);
    }

    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public SagaInstanceEntity finalizeCompensationSuccess(
            UUID sagaId,
            String sagaType,
            UUID eventId,
            String rootCause
    ) {
        Instant now = Instant.now(clock);
        SagaInstanceEntity saga = loadSaga(sagaId);
        findStep(saga, STEP_CREATE_EVENT)
                .ifPresent(step -> step.setStatus(SagaStepStatus.COMPENSATED));
        saga.getParticipations().clear();
        saga.setStatus(SagaStatus.COMPENSATED);
        saga.setMessage("Compensated. Root cause: " + rootCause);
        saga.setFinishedAt(now);

        eventPublisher.enqueueInCurrentTransaction(
                SagaEvent.compensated(sagaId, sagaType, eventId, rootCause, now)
        );
        return hydrate(saga);
    }

    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public SagaInstanceEntity finalizeCompensationFailure(
            UUID sagaId,
            String sagaType,
            UUID eventId,
            String rootCause,
            String compensationError
    ) {
        Instant now = Instant.now(clock);
        SagaInstanceEntity saga = loadSaga(sagaId);
        saga.getParticipations().clear();
        saga.setStatus(SagaStatus.FAILED);
        String failureDetail = "Compensation FAILED: " + compensationError + " (root cause: " + rootCause + ")";
        saga.setMessage(failureDetail);
        saga.setFinishedAt(now);

        eventPublisher.enqueueInCurrentTransaction(
                SagaEvent.compensated(sagaId, sagaType, eventId, failureDetail, now)
        );
        return hydrate(saga);
    }

    private SagaInstanceEntity loadSaga(UUID sagaId) {
        return sagaRepository.findByIdOptional(sagaId)
                .orElseThrow(() -> new SagaNotFoundException(sagaId));
    }

    private java.util.Optional<SagaStepEntity> findStep(SagaInstanceEntity saga, String stepName) {
        return saga.getSteps().stream()
                .filter(step -> stepName.equals(step.getName()))
                .findFirst();
    }

    private SagaInstanceEntity hydrate(SagaInstanceEntity saga) {
        Hibernate.initialize(saga.getSteps());
        Hibernate.initialize(saga.getParticipations());
        return saga;
    }
}
