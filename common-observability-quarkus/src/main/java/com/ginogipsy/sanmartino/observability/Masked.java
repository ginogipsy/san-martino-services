package com.ginogipsy.sanmartino.observability;

import java.lang.annotation.*;

/**
 * Marca un parametro o il valore di ritorno di un metodo intercettato da {@link Logged}
 * come dato sensibile: nei log viene emesso {@code ***} invece del valore reale.
 *
 * <p>Si affianca al mascheramento automatico per nome ({@code password}, {@code token},
 * {@code secret}, ecc.) coprendo sia parametri con nomi generici sia oggetti complessi
 * restituiti dal metodo (es. {@code TokenResponse}).
 */
@Target({ElementType.PARAMETER, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface Masked {
}
