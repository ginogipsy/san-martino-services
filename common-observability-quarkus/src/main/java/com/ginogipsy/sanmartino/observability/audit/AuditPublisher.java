package com.ginogipsy.sanmartino.observability.audit;

/**
 * Porta di uscita per la pubblicazione asincrona degli eventi di audit di business.
 */
@FunctionalInterface
public interface AuditPublisher {

    void publish(AuditEvent event);
}
