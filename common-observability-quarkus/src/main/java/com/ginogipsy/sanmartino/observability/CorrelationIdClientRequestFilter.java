package com.ginogipsy.sanmartino.observability;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.client.ClientRequestContext;
import jakarta.ws.rs.client.ClientRequestFilter;
import jakarta.ws.rs.ext.Provider;
import org.slf4j.MDC;

/**
 * Filtro Jakarta REST Client registrato automaticamente su tutti i client dichiarativi
 * {@code @RegisterRestClient} del microservizio per propagare {@code X-Correlation-Id}
 * nelle chiamate service-to-service (es. {@code saga-orchestrator -> stands-service/events-service}).
 */
@Provider
@ApplicationScoped
public class CorrelationIdClientRequestFilter implements ClientRequestFilter {

    private final QuarkusObservabilityConfig config;

    @Inject
    public CorrelationIdClientRequestFilter(QuarkusObservabilityConfig config) {
        this.config = config;
    }

    @Override
    public void filter(ClientRequestContext requestContext) {
        if (!config.enabled() || !config.correlation().enabled()) {
            return;
        }
        String headerName = config.correlation().headerName();
        String correlationId = MDC.get(config.correlation().mdcKey());
        if (correlationId != null && !correlationId.isBlank()
                && requestContext.getHeaders().getFirst(headerName) == null) {
            requestContext.getHeaders().putSingle(headerName, correlationId);
        }
    }
}
