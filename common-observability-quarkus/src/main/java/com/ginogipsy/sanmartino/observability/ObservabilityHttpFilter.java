package com.ginogipsy.sanmartino.observability;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerResponseContext;
import org.jboss.resteasy.reactive.server.ServerRequestFilter;
import org.jboss.resteasy.reactive.server.ServerResponseFilter;
import org.slf4j.MDC;

import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Filtro HTTP nativo Quarkus REST (compilato a build-time senza overhead {@code @Provider} runtime)
 * che governa il ciclo di vita di {@code X-Correlation-Id}, {@code X-Trace-Id} e MDC per ogni richiesta.
 *
 * <p>Viene eseguito in {@code preMatching} prima dell'autenticazione ({@code AUTHENTICATION - 100})
 * cosi' anche errori {@code 401}/{@code 403}/{@code 404} dispongono del {@code correlationId} nei log
 * JSON ECS e negli header di risposta RFC 7807.
 */
@ApplicationScoped
public class ObservabilityHttpFilter {

    public static final String MDC_HTTP_METHOD = "httpMethod";
    public static final String MDC_HTTP_PATH = "httpPath";
    private static final String REQUEST_CORRELATION_PROPERTY = "sanmartino.observability.correlationId";

    /**
     * Previene Log Injection (CRLF) e HTTP Response Splitting su header provenienti da client non fidati.
     */
    private static final Pattern SAFE_CORRELATION_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    private final QuarkusObservabilityConfig config;

    @Inject
    public ObservabilityHttpFilter(QuarkusObservabilityConfig config) {
        this.config = config;
    }

    public static String resolveCorrelationId(String incoming) {
        if (incoming != null) {
            String trimmed = incoming.trim();
            if (SAFE_CORRELATION_ID.matcher(trimmed).matches()) {
                return trimmed;
            }
        }
        return UUID.randomUUID().toString();
    }

    @ServerRequestFilter(preMatching = true, priority = Priorities.AUTHENTICATION - 100)
    public void onRequest(ContainerRequestContext requestContext) {
        if (!config.enabled()) {
            return;
        }
        if (config.correlation().enabled()) {
            String headerName = config.correlation().headerName();
            String correlationId = resolveCorrelationId(requestContext.getHeaderString(headerName));
            requestContext.setProperty(REQUEST_CORRELATION_PROPERTY, correlationId);
            requestContext.getHeaders().putSingle(headerName, correlationId);

            MDC.put(config.correlation().mdcKey(), correlationId);
            MDC.put(MDC_HTTP_METHOD, requestContext.getMethod());
            String rawPath = requestContext.getUriInfo() != null ? requestContext.getUriInfo().getPath() : "";
            MDC.put(MDC_HTTP_PATH, rawPath.startsWith("/") ? rawPath : "/" + rawPath);
        }
    }

    @ServerResponseFilter
    public void onResponse(ContainerRequestContext requestContext, ContainerResponseContext responseContext) {
        if (!config.enabled()) {
            return;
        }
        try {
            if (config.correlation().enabled()) {
                Object stored = requestContext.getProperty(REQUEST_CORRELATION_PROPERTY);
                String correlationId = stored instanceof String s && !s.isBlank()
                        ? s
                        : resolveCorrelationId(requestContext.getHeaderString(config.correlation().headerName()));
                responseContext.getHeaders().putSingle(config.correlation().headerName(), correlationId);
            }

            if (config.tracing().enabled()) {
                String traceHeader = config.tracing().responseHeaderName();
                SpanContext spanContext = Span.current().getSpanContext();
                if (traceHeader != null && !traceHeader.isBlank() && spanContext != null && spanContext.isValid()) {
                    responseContext.getHeaders().putSingle(traceHeader, spanContext.getTraceId());
                }
            }
        } finally {
            if (config.correlation().enabled()) {
                MDC.remove(config.correlation().mdcKey());
                MDC.remove(MDC_HTTP_METHOD);
                MDC.remove(MDC_HTTP_PATH);
            }
        }
    }
}
