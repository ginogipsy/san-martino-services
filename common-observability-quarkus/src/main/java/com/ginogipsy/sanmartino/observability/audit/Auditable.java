package com.ginogipsy.sanmartino.observability.audit;

import jakarta.enterprise.util.Nonbinding;
import jakarta.interceptor.InterceptorBinding;

import java.lang.annotation.*;

/**
 * Interceptor binding CDI build-time ({@code ArC}) che emette un {@link AuditEvent} al
 * completamento positivo di un'operazione di business.
 *
 * <p><b>Dettaglio cruciale Jakarta CDI:</b> tutti gli attributi sono marcati {@link Nonbinding};
 * senza {@code @Nonbinding}, CDI tratterebbe {@code action}, {@code description} e {@code resourceId}
 * come discriminanti di binding ignorando i metodi con valori diversi da quelli dichiarati sull'interceptor.
 *
 * <p>I campi {@link #description()} e {@link #resourceId()} vengono valutati da
 * {@link AuditExpressionEvaluator} senza dipendere da Spring SpEL (zero reflection arbitraria / zero RCE),
 * mantenendo piena compatibilita' con la sintassi {@code 'testo ' + #param.prop} e {@code #result?.id?.toString()}.
 */
@InterceptorBinding
@Inherited
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface Auditable {

    /**
     * Codice identificativo dell'azione nel formato {@code <DOMINIO>:<AZIONE>} (es. {@code STAND:CREATE}).
     */
    @Nonbinding
    String action();

    /**
     * Descrizione leggibile dell'operazione (supporta espressioni su {@code #param} e {@code #result}).
     */
    @Nonbinding
    String description() default "";

    /**
     * Identificativo della risorsa impattata (es. {@code "#standId?.toString()"} o {@code "#result?.id?.toString()"}).
     */
    @Nonbinding
    String resourceId() default "";
}
