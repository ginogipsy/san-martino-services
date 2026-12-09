package com.ginogipsy.sanmartino.notifications.event;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Contratto JSON degli eventi pubblicati da {@code saga-orchestrator} su {@code sanmartino.saga.events}.
 *
 * <p>{@code ignoreUnknown = true} consente evoluzioni additive dello schema lato producer
 * (*Tolerant Reader*) senza mandare i messaggi nella Dead-Letter Queue.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record SagaEvent(
        String schemaVersion,
        UUID sagaId,
        String sagaType,
        String status,
        UUID eventId,
        List<UUID> standIds,
        String message,
        Instant occurredAt
) {

    public SagaEvent {
        standIds = standIds != null ? List.copyOf(standIds) : List.of();
    }
}
