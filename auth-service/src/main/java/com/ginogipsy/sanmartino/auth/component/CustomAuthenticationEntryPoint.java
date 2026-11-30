package com.ginogipsy.sanmartino.auth.component;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.NonNull;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Restituisce un payload RFC 7807 {@code application/problem+json} coerente con il contratto
 * {@code api/auth-api.yaml} quando una chiamata protetta arriva senza token JWT valido.
 */
@Component
public class CustomAuthenticationEntryPoint implements AuthenticationEntryPoint {

    @Override
    public void commence(
            @NonNull HttpServletRequest request,
            HttpServletResponse response,
            @NonNull AuthenticationException authException
    ) throws IOException {
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);

        String detail = "Token scaduto, mancante o non valido";
        String instance = request.getRequestURI() != null ? request.getRequestURI() : "/v1/auth";
        String json = """
                {"type":"about:blank","title":"Unauthorized","status":401,"detail":"%s","message":"%s","instance":"%s"}"""
                .formatted(detail, detail, instance);
        response.getWriter().write(json);
    }
}