package com.ginogipsy.sanmartino.observability.audit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import java.nio.charset.StandardCharsets;

/**
 * Implementazione asincrona non bloccante di {@link AuditPublisher} su client Apache Kafka nativo.
 *
 * <p>Intenzionalmente priva di annotazioni scope CDI automatiche: in questo modo i microservizi
 * Quarkus stateless/HTTP che non usano Kafka (es. {@code auth-service}, {@code events-service})
 * e i puri consumer Kafka ({@code notifications-service}, {@code audit-service}) non aprono socket
 * producer superflui ne' richiedono {@code kafka-clients} sul classpath. I microservizi produttori
 * di eventi di business (es. {@code stands-service}) la espongono tramite un semplice {@code @Produces}.
 */
public class KafkaProducerAuditPublisher implements AuditPublisher {

    private static final Logger LOG = LoggerFactory.getLogger(KafkaProducerAuditPublisher.class);

    private final Producer<String, String> producer;
    private final String topic;
    private final String correlationHeaderName;
    private final String correlationMdcKey;
    private final ObjectMapper objectMapper;

    public KafkaProducerAuditPublisher(
            Producer<String, String> producer,
            String topic,
            String correlationHeaderName,
            String correlationMdcKey
    ) {
        this.producer = producer;
        this.topic = topic;
        this.correlationHeaderName = correlationHeaderName;
        this.correlationMdcKey = correlationMdcKey;
        this.objectMapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    @Override
    public void publish(AuditEvent event) {
        try {
            String payload = objectMapper.writeValueAsString(event);
            ProducerRecord<String, String> record = new ProducerRecord<>(topic, event.serviceId(), payload);

            String correlationId = event.correlationId() != null && !event.correlationId().isBlank()
                    ? event.correlationId()
                    : MDC.get(correlationMdcKey);
            if (correlationId != null && !correlationId.isBlank()
                    && record.headers().lastHeader(correlationHeaderName) == null) {
                record.headers().add(correlationHeaderName, correlationId.getBytes(StandardCharsets.UTF_8));
            }

            producer.send(record, (metadata, exception) -> {
                if (exception != null) {
                    LOG.error("Impossibile pubblicare evento di audit {} su topic {}: {}",
                            event.id(), topic, exception.getMessage());
                } else {
                    LOG.debug("Evento di audit {} [{}] pubblicato su {}@{}:{}",
                            event.id(), event.action(), metadata.topic(), metadata.partition(), metadata.offset());
                }
            });
        } catch (Exception ex) {
            LOG.error("Errore durante la serializzazione/invio dell'evento di audit {}: {}",
                    event.id(), ex.getMessage(), ex);
        }
    }
}
