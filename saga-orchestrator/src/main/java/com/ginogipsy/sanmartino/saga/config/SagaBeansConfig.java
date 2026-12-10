package com.ginogipsy.sanmartino.saga.config;

import com.ginogipsy.sanmartino.observability.QuarkusObservabilityConfig;
import com.ginogipsy.sanmartino.observability.audit.AuditPublisher;
import com.ginogipsy.sanmartino.observability.audit.KafkaProducerAuditPublisher;
import com.ginogipsy.sanmartino.observability.audit.NoOpAuditPublisher;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.Properties;

/**
 * Configurazione CDI build-time ({@code ArC}) per {@link Clock}, per il {@link KafkaProducer}
 * idempotente condiviso (thread-safe) usato sia dal relay del Transactional Outbox
 * ({@code sanmartino.saga.events}) sia da {@code @Auditable} ({@code sanmartino.audit.events}).
 */
@ApplicationScoped
public class SagaBeansConfig {

    private static final Logger LOG = LoggerFactory.getLogger(SagaBeansConfig.class);

    private final QuarkusObservabilityConfig observabilityConfig;
    private final Optional<String> bootstrapServers;
    private KafkaProducer<String, String> sharedProducer;

    public SagaBeansConfig(
            QuarkusObservabilityConfig observabilityConfig,
            @ConfigProperty(name = "kafka.bootstrap.servers") Optional<String> bootstrapServers
    ) {
        this.observabilityConfig = observabilityConfig;
        this.bootstrapServers = bootstrapServers;
    }

    @PostConstruct
    void initProducer() {
        String brokers = bootstrapServers.map(String::trim).orElse("");
        if (brokers.isEmpty()) {
            LOG.info("kafka.bootstrap.servers non configurato: KafkaProducer disabilitato (eventi mantenuti in saga_outbox_events)");
            return;
        }
        Properties props = new Properties();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, brokers);
        props.put(ProducerConfig.CLIENT_ID_CONFIG, "saga-orchestrator-producer");
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        props.put(ProducerConfig.ACKS_CONFIG, "all");
        props.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        props.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, 10_000);
        props.put(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, 5_000);
        props.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, 3_000);
        this.sharedProducer = new KafkaProducer<>(props);
        LOG.info("KafkaProducer idempotente inizializzato verso {}", brokers);
    }

    @Produces
    @ApplicationScoped
    public Clock clock() {
        return Clock.systemUTC();
    }

    public Optional<Producer<String, String>> kafkaProducer() {
        return Optional.ofNullable(sharedProducer);
    }

    @Produces
    @ApplicationScoped
    public AuditPublisher auditPublisher() {
        if (!observabilityConfig.enabled()
                || !observabilityConfig.audit().enabled()
                || sharedProducer == null) {
            LOG.info("Audit Kafka disabilitato o broker assente: attivo NoOpAuditPublisher");
            return new NoOpAuditPublisher();
        }
        return new KafkaProducerAuditPublisher(
                sharedProducer,
                observabilityConfig.audit().topic(),
                observabilityConfig.correlation().headerName(),
                observabilityConfig.correlation().mdcKey()
        );
    }

    @PreDestroy
    void closeProducer() {
        if (sharedProducer != null) {
            try {
                sharedProducer.close(Duration.ofSeconds(3));
            } catch (RuntimeException ex) {
                LOG.warn("Errore in chiusura del KafkaProducer: {}", ex.getMessage());
            }
        }
    }
}
