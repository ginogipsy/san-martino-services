package com.ginogipsy.sanmartino.observability.kafka;

import com.ginogipsy.sanmartino.observability.ObservabilityHttpFilter;
import org.apache.kafka.clients.producer.ProducerInterceptor;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.header.Headers;
import org.slf4j.MDC;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Interceptor Apache Kafka per la propagazione di {@code X-Correlation-Id} tra microservizi
 * asincroni Quarkus (SmallRye Reactive Messaging) e Spring Boot.
 *
 * <p>Espone inoltre l'helper statico {@link #extractOrGenerateCorrelationId(Headers, String)}
 * per i consumer {@code @Incoming} Quarkus (Step 5: {@code audit-service}, {@code notifications-service}).
 */
public class KafkaCorrelationInterceptor<K, V> implements ProducerInterceptor<K, V> {

    public static final String HEADER_NAME_CONFIG = "sanmartino.observability.header";
    public static final String MDC_KEY_CONFIG = "sanmartino.observability.mdc-key";
    public static final String DEFAULT_HEADER_NAME = "X-Correlation-Id";
    public static final String DEFAULT_MDC_KEY = "correlationId";

    private String headerName = DEFAULT_HEADER_NAME;
    private String mdcKey = DEFAULT_MDC_KEY;

    public static String extractOrGenerateCorrelationId(Headers headers, String headerName) {
        if (headers != null && headerName != null) {
            Header header = headers.lastHeader(headerName);
            if (header != null && header.value() != null) {
                String raw = new String(header.value(), StandardCharsets.UTF_8);
                return ObservabilityHttpFilter.resolveCorrelationId(raw);
            }
        }
        return ObservabilityHttpFilter.resolveCorrelationId(null);
    }

    private static String value(Map<String, ?> configs, String key, String fallback) {
        Object configured = configs != null ? configs.get(key) : null;
        return configured != null ? configured.toString() : fallback;
    }

    @Override
    public void configure(Map<String, ?> configs) {
        this.headerName = value(configs, HEADER_NAME_CONFIG, DEFAULT_HEADER_NAME);
        this.mdcKey = value(configs, MDC_KEY_CONFIG, DEFAULT_MDC_KEY);
    }

    @Override
    public ProducerRecord<K, V> onSend(ProducerRecord<K, V> record) {
        String correlationId = MDC.get(mdcKey);
        if (correlationId != null && !correlationId.isBlank()) {
            Headers headers = record.headers();
            if (headers.lastHeader(headerName) == null) {
                headers.add(headerName, correlationId.getBytes(StandardCharsets.UTF_8));
            }
        }
        return record;
    }

    @Override
    public void onAcknowledgement(RecordMetadata metadata, Exception exception) {
        // Nessuna azione richiesta sull'ack asincrono
    }

    @Override
    public void close() {
        // Nessuna risorsa da rilasciare
    }
}
