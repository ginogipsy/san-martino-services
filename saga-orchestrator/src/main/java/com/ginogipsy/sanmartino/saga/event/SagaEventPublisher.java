package com.ginogipsy.sanmartino.saga.event;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ginogipsy.sanmartino.observability.QuarkusObservabilityConfig;
import com.ginogipsy.sanmartino.saga.config.SagaBeansConfig;
import com.ginogipsy.sanmartino.saga.domain.SagaOutboxEventEntity;
import com.ginogipsy.sanmartino.saga.domain.SagaOutboxRepository;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Implementazione del <b>Transactional Outbox Pattern</b> per gli eventi di saga:
 * <ol>
 *   <li>{@link #enqueueInCurrentTransaction(SagaEvent)} persiste il payload JSON in {@code saga_outbox_events}
 *       nella <b>stessa transazione PostgreSQL</b> che chiude la saga (zero <i>dual-write</i>).</li>
 *   <li>{@link #dispatchPendingBestEffort()} tenta il flush immediato dopo il commit DB per latenza sub-ms,
 *       mentre {@link #scheduledRelay()} riesegue periodicamente i record rimasti {@code PENDING} con
 *       {@code FOR UPDATE SKIP LOCKED} in caso di indisponibilita' temporanea di Kafka o crash del pod.</li>
 * </ol>
 */
@ApplicationScoped
public class SagaEventPublisher {

    private static final Logger LOG = LoggerFactory.getLogger(SagaEventPublisher.class);
    private static final long SEND_ACK_TIMEOUT_SECONDS = 4L;

    private final SagaOutboxRepository outboxRepository;
    private final SagaBeansConfig beansConfig;
    private final QuarkusObservabilityConfig observabilityConfig;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final String topic;
    private final int batchSize;

    public SagaEventPublisher(
            SagaOutboxRepository outboxRepository,
            SagaBeansConfig beansConfig,
            QuarkusObservabilityConfig observabilityConfig,
            ObjectMapper objectMapper,
            Clock clock,
            @ConfigProperty(name = "sanmartino.kafka.topics.saga-events", defaultValue = "sanmartino.saga.events")
            String topic,
            @ConfigProperty(name = "sanmartino.outbox.batch-size", defaultValue = "50")
            int batchSize
    ) {
        this.outboxRepository = outboxRepository;
        this.beansConfig = beansConfig;
        this.observabilityConfig = observabilityConfig;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.topic = topic;
        this.batchSize = batchSize;
    }

    /**
     * Esegue {@code action} con l'MDC specificato, ripristinando sempre il contesto precedente del thread.
     */
    static void withContext(Map<String, String> context, Runnable action) {
        Map<String, String> previous = MDC.getCopyOfContextMap();
        apply(context);
        try {
            action.run();
        } finally {
            apply(previous);
        }
    }

    /**
     * Accoda l'evento nella tabella {@code saga_outbox_events} partecipando alla transazione JTA obbligatoria
     * del chiamante ({@code TxType.MANDATORY}): se la transazione della saga fa rollback, anche l'evento scompare.
     */
    @Transactional(Transactional.TxType.MANDATORY)
    public SagaOutboxEventEntity enqueueInCurrentTransaction(SagaEvent event) {
        String jsonPayload = serializePayload(event);
        String mdcKey = observabilityConfig.correlation().mdcKey();
        String correlationId = MDC.get(mdcKey);

        SagaOutboxEventEntity outbox = new SagaOutboxEventEntity(
                UUID.randomUUID(),
                event.sagaId(),
                topic,
                event.sagaId().toString(),
                jsonPayload,
                correlationId,
                Instant.now(clock)
        );
        outboxRepository.persist(outbox);
        return outbox;
    }

    /**
     * Flush immediato best-effort invocato subito dopo il commit della transazione locale della saga.
     * Eventuali errori di rete verso Kafka non vengono propagati al client HTTP: il record resta {@code PENDING}
     * in {@code saga_outbox_events} e verra' pubblicato da {@link #scheduledRelay()}.
     */
    public int dispatchPendingBestEffort() {
        try {
            return relayPendingBatch();
        } catch (RuntimeException ex) {
            LOG.warn("Flush immediato outbox rimandato al poller schedulato: {}", ex.getMessage());
            return 0;
        }
    }

    @Scheduled(
            every = "${sanmartino.outbox.poll-interval:5s}",
            concurrentExecution = Scheduled.ConcurrentExecution.SKIP
    )
    void scheduledRelay() {
        relayPendingBatch();
    }

    @Transactional
    public int relayPendingBatch() {
        Optional<Producer<String, String>> maybeProducer = beansConfig.kafkaProducer();
        if (maybeProducer.isEmpty()) {
            return 0;
        }
        Producer<String, String> producer = maybeProducer.get();
        List<SagaOutboxEventEntity> pending = outboxRepository.claimPendingBatch(batchSize);
        if (pending.isEmpty()) {
            return 0;
        }

        String headerName = observabilityConfig.correlation().headerName();
        String mdcKey = observabilityConfig.correlation().mdcKey();
        int publishedCount = 0;

        for (SagaOutboxEventEntity item : pending) {
            Map<String, String> itemContext = item.getCorrelationId() != null && !item.getCorrelationId().isBlank()
                    ? Map.of(mdcKey, item.getCorrelationId())
                    : null;
            ProducerRecord<String, String> record = new ProducerRecord<>(
                    item.getTopic(),
                    item.getEventKey(),
                    item.getPayload()
            );
            if (item.getCorrelationId() != null && !item.getCorrelationId().isBlank()) {
                record.headers().add(headerName, item.getCorrelationId().getBytes(StandardCharsets.UTF_8));
            }

            try {
                producer.send(record).get(SEND_ACK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                item.markPublished(Instant.now(clock));
                publishedCount++;
                withContext(itemContext, () -> LOG.info(
                        "Published saga outbox event {} (sagaId={}) to {}",
                        item.getId(), item.getSagaId(), item.getTopic()
                ));
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                item.recordFailure("Interrupted while awaiting Kafka ack");
                withContext(itemContext, () -> LOG.warn(
                        "Interrupted publishing saga outbox event {}: {}",
                        item.getId(), ex.getMessage()
                ));
                break;
            } catch (ExecutionException | TimeoutException | RuntimeException ex) {
                String causeMessage = ex.getCause() != null ? ex.getCause().getMessage() : ex.getMessage();
                item.recordFailure(causeMessage);
                withContext(itemContext, () -> LOG.error(
                        "Failed to publish saga outbox event {} (attempt {}): {}",
                        item.getId(), item.getAttempts(), causeMessage
                ));
            }
        }
        return publishedCount;
    }

    private String serializePayload(SagaEvent event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Unable to serialize SagaEvent " + event.sagaId(), ex);
        }
    }

    private static void apply(Map<String, String> context) {
        if (context == null) {
            MDC.clear();
        } else {
            MDC.setContextMap(context);
        }
    }
}
