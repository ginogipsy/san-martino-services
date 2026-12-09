package com.ginogipsy.sanmartino.observability;

import jakarta.interceptor.InterceptorBinding;

import java.lang.annotation.*;

/**
 * Interceptor binding CDI build-time ({@code ArC}) per il logging strutturato automatico
 * di risorse REST, application service o consumer Kafka su Quarkus.
 *
 * <p>A differenza dei pointcut AspectJ valutati a runtime in Spring AOP, {@code ArC} genera
 * a tempo di compilazione sottoclassi leggere prive di reflection solo per le classi o i
 * metodi annotati {@code @Logged}.
 */
@InterceptorBinding
@Inherited
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface Logged {
}
