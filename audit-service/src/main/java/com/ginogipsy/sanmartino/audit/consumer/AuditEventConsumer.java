package com.ginogipsy.sanmartino.audit.consumer;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ginogipsy.sanmartino.audit.service.AuditLogService;
import com.ginogipsy.sanmartino.observability.Logged;
import com.ginogipsy.sanmartino.observability.QuarkusObservabilityConfig;
import com.ginogipsy.sanmartino.observability.audit.AuditEvent;
import com.ginogipsy.sanmartino.observability.kafka.KafkaCorrelationInterceptor;
import io.smallrye.common.annotation.RunOnVirtualThread;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.eclipse.microprofile.reactive.messaging.Incoming;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Consumer Event-Driven SmallRye Reactive Messaging sul canale {@code audit-events}
 * (topic Kafka {@code sanmartino.audit.events}).
 *
 * <p>Esegue la deserializzazione JSON e la persistenza JDBC PostgreSQL su <b>Java 25 Virtual Threads</b>
 * ({@link RunOnVirtualThread}), propagando {@code X-Correlation-Id} nell'MDC e instradando eventuali
 * record corrotti (<i>poison pill</i>) nella Dead-Letter Queue ({@code sanmartino.audit.events.dlq}).
 */
@Logged
@ApplicationScoped
public class AuditEventConsumer {

    private static final Logger LOG = LoggerFactory.getLogger(AuditEventConsumer.class);

    private AuditLogService auditLogService;
    private ObjectMapper objectMapper;
    private QuarkusObservabilityConfig observabilityConfig;

    AuditEventConsumer() {
        // Costruttore package-private richiesto dai client proxy ArC @ApplicationScoped
    }

    @Inject
    public AuditEventConsumer(
            AuditLogService auditLogService,
            ObjectMapper objectMapper,
            QuarkusObservabilityConfig observabilityConfig
    ) {
        this.auditLogService = auditLogService;
        this.objectMapper = objectMapper;
        this.observabilityConfig = observabilityConfig;
    }

    @Incoming("audit-events")
    @RunOnVirtualThread
    public void onAuditEvent(ConsumerRecord<String, String> record) {
        if (record == null || record.value() == null || record.value().isBlank()) {
            LOG.warn("Ricevuto record di audit vuoto su Kafka, scartato");
            return;
        }
        KafkaCorrelationInterceptor.runWithCorrelationMdc(
                record.headers(),
                observabilityConfig,
                () -> processPayload(record.value())
        );
    }

    private void processPayload(String rawJson) {
        final AuditEvent event;
        try {
            event = objectMapper.readValue(rawJson, AuditEvent.class);
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("Payload JSON AuditEvent non valido", ex);
        }
        auditLogService.recordEvent(event);
    }
}
