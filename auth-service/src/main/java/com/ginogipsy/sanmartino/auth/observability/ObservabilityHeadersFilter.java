package com.ginogipsy.sanmartino.auth.observability;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerResponseContext;
import org.jboss.logging.MDC;
import org.jboss.resteasy.reactive.server.ServerRequestFilter;
import org.jboss.resteasy.reactive.server.ServerResponseFilter;

import java.util.UUID;

/**
 * Filtro HTTP nativo Quarkus REST (registrato a build-time senza {@code @Provider})
 * per propagazione di {@code X-Correlation-Id} e {@code X-Trace-Id} e arricchimento MDC.
 *
 * <p>Costituisce il prototipo architetturale che nello Step 3 confluira' nella libreria
 * condivisa {@code common-observability-quarkus}.
 */
@ApplicationScoped
public class ObservabilityHeadersFilter {

    public static final String CORRELATION_ID_HEADER = "X-Correlation-Id";
    public static final String TRACE_ID_HEADER = "X-Trace-Id";
    public static final String MDC_CORRELATION_ID_KEY = "correlationId";
    private static final String REQUEST_CORRELATION_PROPERTY = "sanmartino.correlationId";

    private static boolean isValidCorrelationId(String value) {
        if (value == null || value.isBlank() || value.length() > 128) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                return false;
            }
        }
        return true;
    }

    @ServerRequestFilter(preMatching = true)
    public void onRequest(ContainerRequestContext requestContext) {
        String incoming = requestContext.getHeaderString(CORRELATION_ID_HEADER);
        String correlationId = isValidCorrelationId(incoming)
                ? incoming.trim()
                : UUID.randomUUID().toString();
        requestContext.setProperty(REQUEST_CORRELATION_PROPERTY, correlationId);
        MDC.put(MDC_CORRELATION_ID_KEY, correlationId);
    }

    @ServerResponseFilter
    public void onResponse(ContainerRequestContext requestContext, ContainerResponseContext responseContext) {
        try {
            Object stored = requestContext.getProperty(REQUEST_CORRELATION_PROPERTY);
            String correlationId = stored instanceof String s && !s.isBlank()
                    ? s
                    : UUID.randomUUID().toString();
            responseContext.getHeaders().putSingle(CORRELATION_ID_HEADER, correlationId);

            SpanContext spanContext = Span.current().getSpanContext();
            if (spanContext != null && spanContext.isValid()) {
                responseContext.getHeaders().putSingle(TRACE_ID_HEADER, spanContext.getTraceId());
            }
        } finally {
            MDC.remove(MDC_CORRELATION_ID_KEY);
        }
    }
}
