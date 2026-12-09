package com.ginogipsy.sanmartino.notifications.event;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ginogipsy.sanmartino.notifications.push.PushNotificationSender;
import com.ginogipsy.sanmartino.notifications.push.PushNotificationSender.PushMessage;
import com.ginogipsy.sanmartino.observability.Logged;
import com.ginogipsy.sanmartino.observability.QuarkusObservabilityConfig;
import com.ginogipsy.sanmartino.observability.kafka.KafkaCorrelationInterceptor;
import io.smallrye.common.annotation.RunOnVirtualThread;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.eclipse.microprofile.reactive.messaging.Incoming;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;

/**
 * Consumer Event-Driven SmallRye Reactive Messaging sul canale {@code saga-events}
 * (topic Kafka {@code sanmartino.saga.events}).
 *
 * <p>Scelte architetturali Cloud-Native:
 * <ul>
 *   <li>{@link RunOnVirtualThread}: l'I/O sincrono verso Firebase Cloud Messaging viene eseguito
 *       su Virtual Threads Java 25 senza mai bloccare l'event-loop Vert.x del connettore Kafka.</li>
 *   <li>Deserializzazione esplicita da {@link ConsumerRecord} UTF-8: in caso di JSON corrotto
 *       (<i>poison pill</i>), l'eccezione attiva la {@code failure-strategy: dead-letter-queue}
 *       preservando il payload grezzo originale in {@code sanmartino.saga.events.dlq} e avanzando
 *       l'offset senza bloccare la partizione.</li>
 *   <li>Propagazione {@code X-Correlation-Id} dagli header Kafka all'MDC per tracciabilita'
 *       end-to-end su Loki/Grafana.</li>
 * </ul>
 */
@Logged
@ApplicationScoped
public class SagaEventConsumer {

    private static final Logger LOG = LoggerFactory.getLogger(SagaEventConsumer.class);

    private PushNotificationSender pushSender;
    private ObjectMapper objectMapper;
    private QuarkusObservabilityConfig observabilityConfig;

    SagaEventConsumer() {
        // Costruttore package-private richiesto dai client proxy ArC @ApplicationScoped
    }

    @Inject
    public SagaEventConsumer(
            PushNotificationSender pushSender,
            ObjectMapper objectMapper,
            QuarkusObservabilityConfig observabilityConfig
    ) {
        this.pushSender = pushSender;
        this.objectMapper = objectMapper;
        this.observabilityConfig = observabilityConfig;
    }

    @Incoming("saga-events")
    @RunOnVirtualThread
    public void onSagaEvent(ConsumerRecord<String, String> record) {
        if (record == null || record.value() == null || record.value().isBlank()) {
            LOG.warn("Ricevuto record SagaEvent vuoto su Kafka, scartato");
            return;
        }
        KafkaCorrelationInterceptor.runWithCorrelationMdc(
                record.headers(),
                observabilityConfig,
                () -> processPayload(record.value())
        );
    }

    private void processPayload(String rawJson) {
        final SagaEvent event;
        try {
            event = objectMapper.readValue(rawJson, SagaEvent.class);
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("Payload JSON SagaEvent non valido", ex);
        }

        if (event.status() == null || event.status().isBlank()) {
            throw new IllegalArgumentException("Campo obbligatorio 'status' mancante in SagaEvent");
        }

        LOG.info("Received saga event: sagaId={} type={} status={} eventId={}",
                event.sagaId(), event.sagaType(), event.status(), event.eventId());

        switch (event.status()) {
            case "COMPLETED" -> handleCompleted(event);
            case "COMPENSATED" -> handleCompensated(event);
            default -> LOG.warn("Unknown saga status: {}", event.status());
        }
    }

    private void handleCompleted(SagaEvent event) {
        if ("CreateEventWithStands".equals(event.sagaType())) {
            PushMessage message = new PushMessage(
                    "Nuova edizione di San Martino!",
                    "Ci sono novita' per la prossima festa. Apri l'app per scoprirle.",
                    Map.of(
                            "eventId", String.valueOf(event.eventId()),
                            "type", "new-edition"
                    )
            );
            pushSender.sendToTopic("all-users", message);
        }
    }

    private void handleCompensated(SagaEvent event) {
        LOG.warn("Saga {} compensated (no push sent). Root cause: {}",
                event.sagaId(), event.message());
    }
}
