package com.ginogipsy.sanmartino.observability.audit;

import java.time.Instant;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Evento immutabile di audit trail di business, wire-compatibile via JSON su Kafka
 * ({@code sanmartino.audit.events}) tra microservizi Quarkus e Spring Boot.
 *
 * @param id            identificativo univoco dell'evento (UUID)
 * @param serviceId     identificativo del microservizio sorgente (es. {@code stands-service})
 * @param action        codice dell'operazione di business ({@code <DOMINIO>:<AZIONE>})
 * @param userId        identificativo dell'autore ({@code sub} da JWT o {@code anonymous})
 * @param username      username dell'operatore ({@code preferred_username} da JWT)
 * @param resourceId    identificativo dell'entita' impattata
 * @param description   descrizione testuale dell'operazione
 * @param correlationId correlation ID distribuito della richiesta
 * @param timestamp     istante temporale UTC dell'evento
 * @param metadata      attributi contestuali serializzabili in JSONB
 */
public record AuditEvent(
        String id,
        String serviceId,
        String action,
        String userId,
        String username,
        String resourceId,
        String description,
        String correlationId,
        Instant timestamp,
        Map<String, Object> metadata
) {
    private static final Pattern ACTION_PATTERN = Pattern.compile("^[A-Z0-9_]+:[A-Z0-9_]+$");

    public AuditEvent {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Audit id cannot be null or blank");
        }
        if (serviceId == null || serviceId.isBlank()) {
            throw new IllegalArgumentException("serviceId cannot be null or blank");
        }
        if (action == null || action.isBlank()) {
            throw new IllegalArgumentException("action cannot be null or blank");
        }
        if (!ACTION_PATTERN.matcher(action).matches()) {
            throw new IllegalArgumentException(
                    "Action format non valido: '" + action + "'. Il formato atteso e' <DOMINIO>:<AZIONE> (es. STAND:CREATE)");
        }
        if (timestamp == null) {
            timestamp = Instant.now();
        }
        if (metadata == null) {
            metadata = Map.of();
        }
    }
}
