package com.ginogipsy.sanmartino.events.service;

import com.ginogipsy.sanmartino.events.domain.EventEntity;
import com.ginogipsy.sanmartino.events.domain.EventRepository;
import com.ginogipsy.sanmartino.observability.Logged;
import com.ginogipsy.sanmartino.observability.audit.Auditable;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Servizio applicativo di dominio per la gestione delle edizioni della festa.
 *
 * <p>Scelte architetturali Quarkus 3.40 LTS:
 * <ul>
 *     <li>Le letture ({@code find*}) non aprono una transazione JTA Narayana superflua:
 *         Agroal acquisisce la connessione in auto-commit per la singola {@code SELECT},
 *         evitando i round-trip {@code BEGIN}/{@code COMMIT} verso PostgreSQL.</li>
 *     <li>Le mutazioni ({@code create}, {@code update}, {@code delete}) usano {@link Transactional}
 *         (priorita' CDI {@code 200}), avvolto all'esterno da {@code AuditInterceptor}
 *         (priorita' {@code 150}) e {@code LoggingInterceptor} (priorita' {@code 100}):
 *         nessun evento di audit fantasma viene emesso se la transazione DB fallisce.</li>
 * </ul>
 */
@Logged
@ApplicationScoped
public class EventService {

    private final EventRepository repository;
    private final Clock clock;

    @Inject
    public EventService(EventRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    private static void validateDates(LocalDate startDate, LocalDate endDate) {
        if (startDate == null || endDate == null) {
            throw new IllegalArgumentException("startDate ed endDate sono obbligatorie");
        }
        if (endDate.isBefore(startDate)) {
            throw new IllegalArgumentException("endDate non può essere antecedente a startDate");
        }
    }

    public List<EventEntity> findAll() {
        return repository.findAllOrdered();
    }

    public List<EventEntity> findUpcoming() {
        return repository.findUpcoming(today());
    }

    public List<EventEntity> findPast() {
        return repository.findPast(today());
    }

    public EventEntity findById(UUID id) {
        return repository.findByIdOptional(id)
                .orElseThrow(() -> new EventNotFoundException(id));
    }

    @Transactional
    @Auditable(
            action = "EVENT:CREATE",
            resourceId = "#result?.id?.toString()",
            description = "'Creata edizione ' + #event.name"
    )
    public EventEntity create(EventEntity event) {
        validateDates(event.getStartDate(), event.getEndDate());
        event.setId(UUID.randomUUID());
        repository.persistAndFlush(event);
        return event;
    }

    @Transactional
    @Auditable(
            action = "EVENT:UPDATE",
            resourceId = "#id?.toString()",
            description = "'Aggiornata edizione ' + #update.name"
    )
    public EventEntity update(UUID id, EventEntity update) {
        validateDates(update.getStartDate(), update.getEndDate());
        EventEntity current = findById(id);
        current.setName(update.getName());
        current.setPlace(update.getPlace());
        current.setStartDate(update.getStartDate());
        current.setEndDate(update.getEndDate());
        current.setDescriptionIt(update.getDescriptionIt());
        current.setDescriptionEn(update.getDescriptionEn());
        repository.flush();
        return current;
    }

    @Transactional
    @Auditable(
            action = "EVENT:DELETE",
            resourceId = "#id?.toString()",
            description = "'Eliminata edizione ' + #id"
    )
    public void delete(UUID id) {
        if (!repository.deleteById(id)) {
            throw new EventNotFoundException(id);
        }
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }
}
