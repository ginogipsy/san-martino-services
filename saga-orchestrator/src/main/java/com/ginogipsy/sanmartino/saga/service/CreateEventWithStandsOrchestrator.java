package com.ginogipsy.sanmartino.saga.service;

import com.ginogipsy.sanmartino.observability.Logged;
import com.ginogipsy.sanmartino.observability.audit.Auditable;
import com.ginogipsy.sanmartino.saga.client.EventsApiClient;
import com.ginogipsy.sanmartino.saga.client.StandsApiClient;
import com.ginogipsy.sanmartino.saga.domain.SagaInstanceEntity;
import com.ginogipsy.sanmartino.saga.event.SagaEventPublisher;
import jakarta.enterprise.context.ApplicationScoped;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Saga orchestrator Cloud-Native per la story {@code CreateEventWithStands}.
 *
 * <p>Architettura senza connessioni DB trattenute durante l'I/O di rete:
 * <ol>
 *   <li>Checkpoint DB breve {@code STARTED}.</li>
 *   <li>HTTP {@code POST /v1/events} (protetto da {@code @Timeout} + {@code @CircuitBreaker}) fuori transazione DB
 *       e checkpoint DB immediato di {@code created_event_id}.</li>
 *   <li>HTTP {@code GET /v1/stands/{id}} (protetto da {@code @Timeout} + {@code @Retry} + {@code @CircuitBreaker})
 *       fuori transazione DB.</li>
 *   <li>Checkpoint DB finale {@code COMPLETED} + scrittura atomica in {@code saga_outbox_events}
 *       (oppure compensazione HTTP {@code DELETE /v1/events/{id}} con {@code @Retry} + outbox {@code COMPENSATED}).</li>
 * </ol>
 */
@Logged
@ApplicationScoped
public class CreateEventWithStandsOrchestrator {

    private static final String SAGA_TYPE = "CreateEventWithStands";
    private static final Logger LOG = LoggerFactory.getLogger(CreateEventWithStandsOrchestrator.class);

    private final SagaPersistenceService persistenceService;
    private final EventsApiClient eventsClient;
    private final StandsApiClient standsClient;
    private final SagaEventPublisher outboxPublisher;

    public CreateEventWithStandsOrchestrator(
            SagaPersistenceService persistenceService,
            EventsApiClient eventsClient,
            StandsApiClient standsClient,
            SagaEventPublisher outboxPublisher
    ) {
        this.persistenceService = persistenceService;
        this.eventsClient = eventsClient;
        this.standsClient = standsClient;
        this.outboxPublisher = outboxPublisher;
    }

    private static String safeMessage(Throwable ex) {
        return ex.getMessage() != null && !ex.getMessage().isBlank()
                ? ex.getMessage()
                : ex.getClass().getSimpleName();
    }

    @Auditable(
            action = "SAGA:CREATE_EVENT_WITH_STANDS",
            description = "'Saga CreateEventWithStands per evento ' + #req.name",
            resourceId = "#result?.id?.toString()"
    )
    public SagaInstanceEntity execute(Request req) {
        validateRequest(req);

        UUID sagaId = persistenceService.startSaga(SAGA_TYPE);

        // Step 1: creazione evento su events-service (nessuna connessione JDBC trattenuta durante l'HTTP call)
        UUID eventId;
        try {
            EventsApiClient.CreatedEvent created = eventsClient.createEvent(toEventRequest(req));
            eventId = created.id();
            persistenceService.markCreateEventCompletedAndStartValidation(sagaId, eventId);
            LOG.info("[saga {}] step1 createEvent OK -> {}", sagaId, eventId);
        } catch (RuntimeException ex) {
            LOG.error("[saga {}] step1 createEvent FAILED: {}", sagaId, ex.getMessage());
            SagaInstanceEntity failed = persistenceService.markCreateEventFailed(
                    sagaId,
                    SAGA_TYPE,
                    safeMessage(ex)
            );
            outboxPublisher.dispatchPendingBestEffort();
            return failed;
        }

        // Step 2: verifica esistenza cantine su stands-service (nessuna connessione JDBC trattenuta)
        try {
            for (UUID standId : req.standIds()) {
                if (!standsClient.standExists(standId)) {
                    throw new IllegalStateException("Stand not found: " + standId);
                }
            }
            LOG.info("[saga {}] step2 validateStands OK ({} stands)", sagaId, req.standIds().size());
        } catch (RuntimeException ex) {
            String rootCause = safeMessage(ex);
            persistenceService.markValidateStandsFailedAndStartCompensation(sagaId, rootCause);
            SagaInstanceEntity compensated = compensateRemoteEvent(sagaId, eventId, rootCause);
            outboxPublisher.dispatchPendingBestEffort();
            return compensated;
        }

        // Step 3: registrazione locale partecipazioni + evento Outbox COMPLETED nella stessa transazione SQL
        try {
            SagaInstanceEntity completed = persistenceService.completeStep2AndRegisterParticipations(
                    sagaId,
                    SAGA_TYPE,
                    eventId,
                    req.standIds()
            );
            LOG.info("[saga {}] step3 registerParticipations & COMPLETED", sagaId);
            outboxPublisher.dispatchPendingBestEffort();
            return completed;
        } catch (RuntimeException ex) {
            String rootCause = safeMessage(ex);
            persistenceService.markRegisterParticipationsFailedAndStartCompensation(
                    sagaId,
                    req.standIds().size(),
                    rootCause
            );
            SagaInstanceEntity compensated = compensateRemoteEvent(sagaId, eventId, rootCause);
            outboxPublisher.dispatchPendingBestEffort();
            return compensated;
        }
    }

    private SagaInstanceEntity compensateRemoteEvent(UUID sagaId, UUID eventIdToDelete, String rootCause) {
        LOG.warn("[saga {}] compensating: deleting event {}", sagaId, eventIdToDelete);
        try {
            eventsClient.deleteEvent(eventIdToDelete);
            return persistenceService.finalizeCompensationSuccess(sagaId, SAGA_TYPE, eventIdToDelete, rootCause);
        } catch (RuntimeException ex) {
            LOG.error("[saga {}] compensation FAILED: {}", sagaId, ex.getMessage());
            return persistenceService.finalizeCompensationFailure(
                    sagaId,
                    SAGA_TYPE,
                    eventIdToDelete,
                    rootCause,
                    safeMessage(ex)
            );
        }
    }

    private void validateRequest(Request req) {
        if (req == null) {
            throw new IllegalArgumentException("Saga request body is required");
        }
        if (req.name() == null || req.name().isBlank()) {
            throw new IllegalArgumentException("Event name is required");
        }
        if (req.place() == null || req.place().isBlank()) {
            throw new IllegalArgumentException("Event place is required");
        }
        if (req.startDate() == null || req.endDate() == null) {
            throw new IllegalArgumentException("Event startDate and endDate are required");
        }
        if (req.endDate().isBefore(req.startDate())) {
            throw new IllegalArgumentException("endDate must be greater than or equal to startDate");
        }
    }

    private EventsApiClient.EventCreateRequest toEventRequest(Request req) {
        return new EventsApiClient.EventCreateRequest(
                req.name(),
                req.place(),
                req.startDate(),
                req.endDate(),
                req.descriptionIt(),
                req.descriptionEn()
        );
    }

    public record Request(
            String name,
            String place,
            LocalDate startDate,
            LocalDate endDate,
            String descriptionIt,
            String descriptionEn,
            List<UUID> standIds
    ) {
        public Request {
            standIds = standIds == null ? List.of() : List.copyOf(standIds);
        }
    }
}
