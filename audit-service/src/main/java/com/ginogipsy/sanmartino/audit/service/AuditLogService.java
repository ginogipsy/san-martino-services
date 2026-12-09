package com.ginogipsy.sanmartino.audit.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ginogipsy.sanmartino.audit.entity.AuditLogEntity;
import com.ginogipsy.sanmartino.audit.repository.AuditLogRepository;
import com.ginogipsy.sanmartino.observability.Logged;
import com.ginogipsy.sanmartino.observability.audit.AuditEvent;
import io.quarkus.hibernate.orm.panache.PanacheQuery;
import io.quarkus.panache.common.Page;
import io.quarkus.panache.common.Sort;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Servizio applicativo per la persistenza idempotente e la ricerca paginata degli audit log.
 *
 * <p>Scelte architetturali:
 * <ul>
 *   <li><b>Idempotenza atomica At-Least-Once:</b> utilizza {@code INSERT ... ON CONFLICT (id) DO NOTHING}
 *       su PostgreSQL (1 solo round-trip SQL, immune a race condition tra Virtual Threads concorrenti
 *       e senza rollback JTA su riconsegna Kafka).</li>
 *   <li><b>Letture auto-commit Agroal:</b> {@link #search} e {@link #getById} evitano l'overhead di
 *       transazioni JTA esplicite ({@code BEGIN}/{@code COMMIT}) sulle query di sola consultazione.</li>
 *   <li><b>Allowlist campi di ordinamento e bound paginazione:</b> previene HQL injection, errori 500
 *       su campi inesistenti e query {@code ?size=} spropositate che saturerebbero la heap del pod.</li>
 * </ul>
 */
@Logged
@ApplicationScoped
public class AuditLogService {

    private static final Logger LOG = LoggerFactory.getLogger(AuditLogService.class);
    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 200;
    private static final Set<String> SORTABLE_FIELDS = Set.of(
            "id", "serviceId", "action", "userId", "username", "resourceId", "correlationId", "timestamp"
    );

    private AuditLogRepository repository;
    private ObjectMapper objectMapper;

    AuditLogService() {
        // Costruttore package-private richiesto dai client proxy ArC @ApplicationScoped
    }

    @Inject
    public AuditLogService(AuditLogRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    private static Sort parseSort(String rawSort) {
        if (rawSort == null || rawSort.isBlank()) {
            return Sort.by("timestamp", Sort.Direction.Descending);
        }
        String[] parts = rawSort.trim().split(",", -1);
        if (parts.length > 2 || parts[0].isBlank()) {
            throw new IllegalArgumentException("Formato parametro 'sort' non valido (atteso 'campo,asc|desc')");
        }
        String field = parts[0].trim();
        if (!SORTABLE_FIELDS.contains(field)) {
            throw new IllegalArgumentException("Campo di ordinamento non consentito: " + field);
        }
        Sort.Direction direction = Sort.Direction.Descending;
        if (parts.length == 2 && !parts[1].isBlank()) {
            String dirToken = parts[1].trim().toLowerCase(Locale.ROOT);
            direction = switch (dirToken) {
                case "asc" -> Sort.Direction.Ascending;
                case "desc" -> Sort.Direction.Descending;
                default -> throw new IllegalArgumentException(
                        "Direzione di ordinamento non valida: " + parts[1] + " (atteso 'asc' o 'desc')");
            };
        }
        return Sort.by(field, direction);
    }

    @Transactional
    public boolean recordEvent(AuditEvent event) {
        if (event.serviceId() == null || event.serviceId().isBlank()) {
            throw new IllegalArgumentException("Campo obbligatorio 'serviceId' mancante in AuditEvent");
        }
        if (event.action() == null || event.action().isBlank()) {
            throw new IllegalArgumentException("Campo obbligatorio 'action' mancante in AuditEvent");
        }

        String resolvedId = (event.id() != null && !event.id().isBlank())
                ? event.id().trim()
                : UUID.randomUUID().toString();
        Instant resolvedTimestamp = event.timestamp() != null ? event.timestamp() : Instant.now();
        String metadataJson = serializeMetadata(event);

        AuditLogEntity entity = new AuditLogEntity(
                resolvedId,
                event.serviceId().trim(),
                event.action().trim(),
                event.userId(),
                event.username(),
                event.resourceId(),
                event.description(),
                event.correlationId(),
                resolvedTimestamp,
                event.metadata()
        );
        boolean inserted = repository.insertIfAbsent(entity, metadataJson);
        if (!inserted) {
            LOG.debug("Evento di audit duplicato ignorato (ON CONFLICT DO NOTHING): id={}", resolvedId);
            return false;
        }
        LOG.info("Salvato audit log: id={}, action={}, service={}",
                entity.getId(), entity.getAction(), entity.getServiceId());
        return true;
    }

    private String serializeMetadata(AuditEvent event) {
        if (event.metadata() == null || event.metadata().isEmpty()) {
            return "{}";
        }
        try {
            return objectMapper.writeValueAsString(event.metadata());
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("Metadati JSON AuditEvent non serializzabili", ex);
        }
    }

    public PageResult search(
            String serviceId,
            String action,
            String userId,
            String resourceId,
            Instant from,
            Instant to,
            Integer page,
            Integer size,
            String sort
    ) {
        int resolvedPage = page != null ? page : 0;
        int resolvedSize = size != null ? size : DEFAULT_PAGE_SIZE;
        if (resolvedPage < 0) {
            throw new IllegalArgumentException("Il parametro 'page' deve essere >= 0");
        }
        if (resolvedSize < 1 || resolvedSize > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("Il parametro 'size' deve essere compreso tra 1 e " + MAX_PAGE_SIZE);
        }
        if (from != null && to != null && from.isAfter(to)) {
            throw new IllegalArgumentException("L'intervallo temporale non e' valido: 'from' successivo a 'to'");
        }

        Sort panacheSort = parseSort(sort);
        PanacheQuery<AuditLogEntity> query = repository.search(
                serviceId,
                action,
                userId,
                resourceId,
                from,
                to,
                panacheSort,
                Page.of(resolvedPage, resolvedSize)
        );
        List<AuditLogEntity> items = query.list();
        long totalElements = query.count();
        int totalPages = totalElements == 0 ? 0 : (int) Math.ceil((double) totalElements / resolvedSize);

        return new PageResult(items, totalElements, totalPages, resolvedSize, resolvedPage);
    }

    public AuditLogEntity getById(String id) {
        return repository.findByIdOptional(id)
                .orElseThrow(() -> new AuditNotFoundException(id));
    }

    public record PageResult(
            List<AuditLogEntity> items,
            long totalElements,
            int totalPages,
            int size,
            int number
    ) {
        public PageResult {
            items = items != null ? List.copyOf(items) : List.of();
        }
    }
}
