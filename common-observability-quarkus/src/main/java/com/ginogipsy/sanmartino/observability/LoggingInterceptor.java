package com.ginogipsy.sanmartino.observability;

import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.interceptor.AroundInvoke;
import jakarta.interceptor.Interceptor;
import jakarta.interceptor.InvocationContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.StringJoiner;
import java.util.concurrent.TimeUnit;

/**
 * Interceptor CDI build-time ({@code ArC}) associato a {@link Logged}.
 *
 * <p>Ordinamento architetturale della catena di intercettazione:
 * <ul>
 *   <li>{@code PLATFORM_BEFORE + 100} ({@code 100}): {@code LoggingInterceptor} (piu' esterno: misura
 *       l'intera latenza percepita dal chiamante, inclusi flush/commit DB ed eventuali fallimenti JTA);</li>
 *   <li>{@code PLATFORM_BEFORE + 150} ({@code 150}): {@code AuditInterceptor} (emette audit solo a transazione
 *       committata con successo);</li>
 *   <li>{@code PLATFORM_BEFORE + 200} ({@code 200}): {@code @Transactional} Narayana JTA di Quarkus.</li>
 * </ul>
 */
@Logged
@Interceptor
@Priority(Interceptor.Priority.PLATFORM_BEFORE + 100)
public class LoggingInterceptor {

    public static final String MDC_OPERATION = "operation";
    public static final String MDC_DURATION = "durationMs";
    public static final String MDC_OUTCOME = "outcome";

    private static final String OUTCOME_SUCCESS = "success";
    private static final String OUTCOME_FAILURE = "failure";

    private static final ThreadLocal<Invocation> CURRENT = new ThreadLocal<>();

    private final QuarkusObservabilityConfig rootConfig;
    private final LogValueFormatter formatter;
    private final long slowThresholdMillis;

    @Inject
    public LoggingInterceptor(QuarkusObservabilityConfig rootConfig) {
        this.rootConfig = rootConfig;
        QuarkusObservabilityConfig.Logging logging = rootConfig.logging();
        this.formatter = new LogValueFormatter(logging.sensitiveNames(), logging.maxValueLength());
        this.slowThresholdMillis = logging.slowThreshold().toMillis();
    }

    static Class<?> resolveUserClass(Object target, Method method) {
        if (target == null) {
            return method.getDeclaringClass();
        }
        Class<?> current = target.getClass();
        while (current != null
                && current != Object.class
                && (current.isSynthetic()
                || current.getName().endsWith("_Subclass")
                || current.getName().endsWith("_ClientProxy"))) {
            current = current.getSuperclass();
        }
        return current != null && current != Object.class ? current : method.getDeclaringClass();
    }

    private static long millisSince(long startedAtNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAtNanos);
    }

    private static Invocation enter() {
        Invocation invocation = CURRENT.get();
        if (invocation == null) {
            invocation = new Invocation();
            CURRENT.set(invocation);
        }
        invocation.depth++;
        return invocation;
    }

    private static void exit(Invocation invocation) {
        if (--invocation.depth == 0) {
            CURRENT.remove();
        }
    }

    @AroundInvoke
    public Object logInvocation(InvocationContext context) throws Exception {
        if (!rootConfig.enabled() || !rootConfig.logging().enabled()) {
            return context.proceed();
        }

        Method method = context.getMethod();
        Class<?> targetClass = resolveUserClass(context.getTarget(), method);
        Logger log = LoggerFactory.getLogger(targetClass);
        String operation = targetClass.getSimpleName() + "." + method.getName();

        Invocation invocation = enter();
        long startedAt = System.nanoTime();
        logEntry(log, operation, method, context.getParameters());
        try {
            Object result = context.proceed();
            logSuccess(log, operation, method, result, millisSince(startedAt));
            return result;
        } catch (Exception failure) {
            logFailure(log, operation, failure, millisSince(startedAt), invocation);
            throw failure;
        } finally {
            exit(invocation);
        }
    }

    private void logEntry(Logger log, String operation, Method method, Object[] args) {
        if (!log.isDebugEnabled()) {
            return;
        }
        String renderedArgs = rootConfig.logging().logArguments() ? formatArguments(method, args) : "...";
        log.debug(">> {}({})", operation, renderedArgs);
    }

    private void logSuccess(Logger log, String operation, Method method, Object result, long millis) {
        boolean slow = millis >= slowThresholdMillis;
        if (!slow && !log.isDebugEnabled()) {
            return;
        }
        try (MDC.MDCCloseable ignoredOp = MDC.putCloseable(MDC_OPERATION, operation);
             MDC.MDCCloseable ignoredDur = MDC.putCloseable(MDC_DURATION, Long.toString(millis));
             MDC.MDCCloseable ignoredOut = MDC.putCloseable(MDC_OUTCOME, OUTCOME_SUCCESS)) {
            String returned = formatReturnValue(method, result, log.isDebugEnabled());
            if (slow) {
                log.warn("<< {} completed in {} ms, over the {} ms threshold{}",
                        operation, millis, slowThresholdMillis, returned);
            } else {
                log.debug("<< {} completed in {} ms{}", operation, millis, returned);
            }
        }
    }

    private void logFailure(Logger log, String operation, Throwable failure, long millis, Invocation invocation) {
        try (MDC.MDCCloseable ignoredOp = MDC.putCloseable(MDC_OPERATION, operation);
             MDC.MDCCloseable ignoredDur = MDC.putCloseable(MDC_DURATION, Long.toString(millis));
             MDC.MDCCloseable ignoredOut = MDC.putCloseable(MDC_OUTCOME, OUTCOME_FAILURE)) {
            if (invocation.alreadyReported(failure)) {
                log.debug("!! {} propagated {} after {} ms",
                        operation, failure.getClass().getSimpleName(), millis);
                return;
            }
            invocation.markReported(failure);
            if (isExpected(failure)) {
                log.warn("!! {} failed after {} ms: {}: {}",
                        operation, millis, failure.getClass().getSimpleName(), failure.getMessage());
            } else {
                log.error("!! {} failed after {} ms: {}",
                        operation, millis, failure.getClass().getSimpleName(), failure);
            }
        }
    }

    private String formatReturnValue(Method method, Object result, boolean debugEnabled) {
        if (!rootConfig.logging().logReturnValue() || !debugEnabled || method.getReturnType() == void.class) {
            return "";
        }
        if (method.isAnnotationPresent(Masked.class)) {
            return " -> " + LogValueFormatter.MASK;
        }
        return " -> " + formatter.format(result);
    }

    private String formatArguments(Method method, Object[] args) {
        if (args == null || args.length == 0) {
            return "";
        }
        Parameter[] parameters = method.getParameters();
        StringJoiner joiner = new StringJoiner(", ");
        for (int index = 0; index < args.length; index++) {
            Parameter parameter = index < parameters.length ? parameters[index] : null;
            String name = parameter != null ? parameter.getName() : "arg" + index;
            boolean masked = parameter != null && parameter.isAnnotationPresent(Masked.class);
            joiner.add(name + "=" + formatter.format(name, args[index], masked));
        }
        return joiner.toString();
    }

    private boolean isExpected(Throwable failure) {
        String simpleName = failure.getClass().getSimpleName();
        return rootConfig.logging().expectedExceptionSuffixes().stream().anyMatch(simpleName::endsWith);
    }

    private static final class Invocation {
        private int depth;
        private Throwable reported;

        private boolean alreadyReported(Throwable failure) {
            return reported == failure;
        }

        private void markReported(Throwable failure) {
            this.reported = failure;
        }
    }
}
