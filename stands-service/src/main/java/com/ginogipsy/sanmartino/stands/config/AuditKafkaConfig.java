package com.ginogipsy.sanmartino.stands.config;

import com.ginogipsy.sanmartino.observability.QuarkusObservabilityConfig;
import com.ginogipsy.sanmartino.observability.audit.AuditPublisher;
import com.ginogipsy.sanmartino.observability.audit.KafkaProducerAuditPublisher;
import com.ginogipsy.sanmartino.observability.audit.NoOpAuditPublisher;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.Optional;
import java.util.Properties;

/**
 * Configurazione CDI build-time ({@code ArC}) del publisher Kafka asincrono per gli eventi
 * {@code @Auditable} emessi da {@code stands-service} verso il topic {@code sanmartino.audit.events}.
 *
 * <p>Sostituisce il {@code @DefaultBean} {@link NoOpAuditPublisher} quando l'audit è abilitato e
 * {@code kafka.bootstrap.servers} è configurato; nei profili privi di broker (es. {@code %test})
 * degrada in sicurezza su {@link NoOpAuditPublisher} senza aprire socket di rete né rallentare i test.
 */
@ApplicationScoped
public class AuditKafkaConfig {

    private static final Logger LOG = LoggerFactory.getLogger(AuditKafkaConfig.class);

    private KafkaProducer<String, String> kafkaProducer;

    @Produces
    @ApplicationScoped
    public AuditPublisher auditPublisher(
            QuarkusObservabilityConfig observabilityConfig,
            @ConfigProperty(name = "kafka.bootstrap.servers") Optional<String> bootstrapServers
    ) {
        String brokers = bootstrapServers.map(String::trim).orElse("");
        if (!observabilityConfig.enabled()
                || !observabilityConfig.audit().enabled()
                || brokers.isEmpty()) {
            LOG.info("Audit Kafka disabilitato o broker non configurato: attivo NoOpAuditPublisher");
            return new NoOpAuditPublisher();
        }

        Properties props = new Properties();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, brokers);
        props.put(ProducerConfig.CLIENT_ID_CONFIG, "stands-service-audit-producer");
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        props.put(ProducerConfig.ACKS_CONFIG, "1");
        props.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, 10_000);
        props.put(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, 5_000);
        props.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, 2_000);

        this.kafkaProducer = new KafkaProducer<>(props);
        LOG.info("KafkaProducerAuditPublisher inizializzato verso {} sul topic '{}'",
                brokers, observabilityConfig.audit().topic());
        return new KafkaProducerAuditPublisher(
                this.kafkaProducer,
                observabilityConfig.audit().topic(),
                observabilityConfig.correlation().headerName(),
                observabilityConfig.correlation().mdcKey()
        );
    }

    @PreDestroy
    void closeProducer() {
        if (kafkaProducer != null) {
            try {
                kafkaProducer.close(Duration.ofSeconds(2));
            } catch (RuntimeException ex) {
                LOG.warn("Errore in chiusura del KafkaProducer di audit: {}", ex.getMessage());
            }
        }
    }
}
