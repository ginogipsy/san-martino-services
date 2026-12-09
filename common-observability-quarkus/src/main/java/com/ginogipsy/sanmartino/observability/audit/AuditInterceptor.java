package com.ginogipsy.sanmartino.observability.audit;

import com.ginogipsy.sanmartino.observability.QuarkusObservabilityConfig;
import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.interceptor.AroundInvoke;
import jakarta.interceptor.Interceptor;
import jakarta.interceptor.InvocationContext;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Interceptor CDI build-time ({@code ArC}) per l'emissione di {@link AuditEvent}.
 *
 * <p>Priorita' {@code PLATFORM_BEFORE + 150} ({@code 150}): si posiziona <b>all'esterno</b> di
 * {@code @Transactional} ({@code 200}) e <b>all'interno</b> di {@code LoggingInterceptor} ({@code 100}).
 * In questo modo l'evento di audit viene pubblicato <b>solo dopo il commit effettivo</b> della
 * transazione sul database, evitando falsi positivi di audit in caso di rollback in fase di flush/commit.
 */
@Auditable(action = "")
@Interceptor
@Priority(Interceptor.Priority.PLATFORM_BEFORE + 150)
public class AuditInterceptor {

    private static final Logger LOG = LoggerFactory.getLogger(AuditInterceptor.class);

    private final String serviceId;
    private final QuarkusObservabilityConfig config;
    private final AuditPublisher auditPublisher;
    private final AuditUserResolver auditUserResolver;

    @Inject
    public AuditInterceptor(
            @ConfigProperty(name = "quarkus.application.name", defaultValue = "unknown-service") String serviceId,
            QuarkusObservabilityConfig config,
            AuditPublisher auditPublisher,
            AuditUserResolver auditUserResolver
    ) {
        this.serviceId = (serviceId != null && !serviceId.isBlank()) ? serviceId : "unknown-service";
        this.config = config;
        this.auditPublisher = auditPublisher;
        this.auditUserResolver = auditUserResolver;
    }

    private static Auditable resolveEffectiveAuditable(InvocationContext context, Method method) {
        Auditable onMethod = method.getAnnotation(Auditable.class);
        if (onMethod != null) {
            return onMethod;
        }
        Object target = context.getTarget();
        if (target != null) {
            for (Class<?> curr = target.getClass(); curr != null && curr != Object.class; curr = curr.getSuperclass()) {
                Auditable onClass = curr.getAnnotation(Auditable.class);
                if (onClass != null) {
                    return onClass;
                }
            }
        }
        return method.getDeclaringClass().getAnnotation(Auditable.class);
    }

    private static Map<String, Object> buildVariables(Method method, Object[] args, Object result) {
        Map<String, Object> vars = new HashMap<>();
        vars.put("result", result);
        if (args == null) {
            return vars;
        }
        Parameter[] parameters = method.getParameters();
        for (int i = 0; i < args.length; i++) {
            vars.put("a" + i, args[i]);
            vars.put("p" + i, args[i]);
            if (i < parameters.length) {
                vars.put(parameters[i].getName(), args[i]);
            }
        }
        return vars;
    }

    @AroundInvoke
    public Object interceptAudit(InvocationContext context) throws Exception {
        Object result = context.proceed();

        if (!config.enabled() || !config.audit().enabled()) {
            return result;
        }

        try {
            Method method = context.getMethod();
            Auditable auditable = resolveEffectiveAuditable(context, method);
            if (auditable == null) {
                return result;
            }

            String action = auditable.action();
            if (action == null || action.isBlank()) {
                LOG.warn("Metodo {}.{} annotato @Auditable con 'action' vuota: audit ignorato",
                        method.getDeclaringClass().getName(), method.getName());
                return result;
            }

            Map<String, Object> variables = buildVariables(method, context.getParameters(), result);
            String description = AuditExpressionEvaluator.evaluate(auditable.description(), variables);
            String resourceId = AuditExpressionEvaluator.evaluate(auditable.resourceId(), variables);

            AuditUserResolver.AuditUser user = auditUserResolver.resolveUser();
            String correlationId = MDC.get(config.correlation().mdcKey());
            if (correlationId == null || correlationId.isBlank()) {
                correlationId = UUID.randomUUID().toString();
            }

            Map<String, Object> metadata = Map.of(
                    "method", method.getDeclaringClass().getName() + "." + method.getName()
            );

            AuditEvent event = new AuditEvent(
                    UUID.randomUUID().toString(),
                    serviceId,
                    action,
                    user.userId(),
                    user.username(),
                    resourceId,
                    description,
                    correlationId,
                    Instant.now(),
                    metadata
            );

            auditPublisher.publish(event);
        } catch (RuntimeException ex) {
            // Il fallimento dell'audit non deve mai compromettere l'operazione di business gia' completata
            LOG.error("Errore durante la pubblicazione dell'evento di audit: {}", ex.getMessage(), ex);
        }

        return result;
    }
}
