package com.ginogipsy.sanmartino.observability.audit;

import io.quarkus.arc.DefaultBean;
import jakarta.enterprise.context.ApplicationScoped;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Implementazione {@link DefaultBean} usata nei microservizi Quarkus che non pubblicano
 * su Kafka o nei profili di test: qualsiasi bean {@link AuditPublisher} dichiarato dal
 * microservizio la sostituisce automaticamente a build-time in {@code ArC}.
 */
@ApplicationScoped
@DefaultBean
public class NoOpAuditPublisher implements AuditPublisher {

    private static final Logger LOG = LoggerFactory.getLogger(NoOpAuditPublisher.class);

    @Override
    public void publish(AuditEvent event) {
        LOG.debug("AuditPublisher in modalità NoOp: evento [{}] {} per risorsa '{}' non inviato a Kafka",
                event.action(), event.id(), event.resourceId());
    }
}
