package com.ginogipsy.sanmartino.observability.kafka;

import com.ginogipsy.sanmartino.observability.audit.AuditEvent;
import com.ginogipsy.sanmartino.observability.audit.KafkaProducerAuditPublisher;
import org.apache.kafka.clients.producer.MockProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class KafkaObservabilityTest {

    @AfterEach
    void tearDown() {
        MDC.clear();
    }

    @Test
    void producerInterceptorPropagatesCorrelationIdAndExtractorSanitizesCrlf() {
        KafkaCorrelationInterceptor<String, String> interceptor = new KafkaCorrelationInterceptor<>();
        interceptor.configure(Map.of());

        MDC.put("correlationId", "corr-kafka-123");
        ProducerRecord<String, String> record = interceptor.onSend(new ProducerRecord<>("topic", "k", "v"));

        assertThat(record.headers().lastHeader("X-Correlation-Id")).isNotNull();
        assertThat(new String(record.headers().lastHeader("X-Correlation-Id").value(), StandardCharsets.UTF_8))
                .isEqualTo("corr-kafka-123");

        RecordHeaders unsafeHeaders = new RecordHeaders();
        unsafeHeaders.add("X-Correlation-Id", "bad\r\nheader".getBytes(StandardCharsets.UTF_8));
        String sanitized = KafkaCorrelationInterceptor.extractOrGenerateCorrelationId(unsafeHeaders, "X-Correlation-Id");
        assertThat(sanitized).doesNotContain("\r").doesNotContain("\n").isNotBlank();
    }

    @Test
    void kafkaProducerAuditPublisherSerializesEventAndAddsCorrelationHeader() {
        try (MockProducer<String, String> mockProducer =
                     new MockProducer<>(true, null, new StringSerializer(), new StringSerializer())) {
            KafkaProducerAuditPublisher publisher = new KafkaProducerAuditPublisher(
                    mockProducer,
                    "sanmartino.audit.events",
                    "X-Correlation-Id",
                    "correlationId"
            );

            AuditEvent event = new AuditEvent(
                    "evt-001",
                    "stands-service",
                    "STAND:CREATE",
                    "u-1",
                    "mario",
                    "stand-99",
                    "Creata cantina",
                    "corr-999",
                    Instant.parse("2026-11-11T18:00:00Z"),
                    Map.of("method", "StandService.create")
            );

            publisher.publish(event);

            assertThat(mockProducer.history()).hasSize(1);
            ProducerRecord<String, String> sent = mockProducer.history().getFirst();
            assertThat(sent.topic()).isEqualTo("sanmartino.audit.events");
            assertThat(sent.key()).isEqualTo("stands-service");
            assertThat(sent.value())
                    .contains("\"action\":\"STAND:CREATE\"")
                    .contains("\"timestamp\":\"2026-11-11T18:00:00Z\"");
            assertThat(new String(sent.headers().lastHeader("X-Correlation-Id").value(), StandardCharsets.UTF_8))
                    .isEqualTo("corr-999");
        }
    }
}
