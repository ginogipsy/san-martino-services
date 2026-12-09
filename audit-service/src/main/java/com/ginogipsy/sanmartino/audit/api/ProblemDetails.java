package com.ginogipsy.sanmartino.audit.api;

import java.net.URI;

/**
 * Rappresentazione standard <b>RFC 7807 Problem Details for HTTP APIs</b>
 * ({@code application/problem+json}).
 */
public record ProblemDetails(
        URI type,
        String title,
        int status,
        String detail,
        String instance
) {
}
