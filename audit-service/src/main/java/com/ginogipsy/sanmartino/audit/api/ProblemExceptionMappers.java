package com.ginogipsy.sanmartino.audit.api;

import com.ginogipsy.sanmartino.audit.service.AuditNotFoundException;
import io.quarkus.security.AuthenticationFailedException;
import io.quarkus.security.ForbiddenException;
import io.quarkus.security.UnauthorizedException;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.ws.rs.NotAuthorizedException;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import org.jboss.resteasy.reactive.server.ServerExceptionMapper;

import java.net.URI;
import java.time.format.DateTimeParseException;
import java.util.stream.Collectors;

/**
 * Mappatura centralizzata delle eccezioni su formato standard <b>RFC 7807 Problem Details</b>
 * ({@code application/problem+json}) tramite {@link ServerExceptionMapper} indicizzato a build-time.
 */
@ApplicationScoped
public class ProblemExceptionMappers {

    private static final String PROBLEM_MEDIA_TYPE = "application/problem+json";
    private static final URI ABOUT_BLANK = URI.create("about:blank");

    private static String formatViolation(ConstraintViolation<?> violation) {
        String path = violation.getPropertyPath() != null ? violation.getPropertyPath().toString() : "";
        int lastDot = path.lastIndexOf('.');
        String field = lastDot >= 0 ? path.substring(lastDot + 1) : path;
        return field.isBlank() ? violation.getMessage() : field + ": " + violation.getMessage();
    }

    private static Response buildProblem(
            Response.Status status,
            String title,
            String detail,
            UriInfo uriInfo
    ) {
        String safeDetail = (detail != null && !detail.isBlank()) ? detail : title;
        String instance = uriInfo != null && uriInfo.getRequestUri() != null
                ? uriInfo.getRequestUri().getPath()
                : null;
        ProblemDetails problem = new ProblemDetails(
                ABOUT_BLANK,
                title,
                status.getStatusCode(),
                safeDetail,
                instance
        );
        return Response.status(status)
                .type(PROBLEM_MEDIA_TYPE)
                .entity(problem)
                .build();
    }

    @ServerExceptionMapper
    public Response handleUnauthorized(UnauthorizedException ex, UriInfo uriInfo) {
        return buildProblem(
                Response.Status.UNAUTHORIZED,
                "Non autenticato",
                "Autenticazione richiesta o token Bearer mancante.",
                uriInfo
        );
    }

    @ServerExceptionMapper
    public Response handleAuthenticationFailed(AuthenticationFailedException ex, UriInfo uriInfo) {
        return buildProblem(
                Response.Status.UNAUTHORIZED,
                "Token non valido",
                "Il token Bearer fornito non e' valido o e' scaduto.",
                uriInfo
        );
    }

    @ServerExceptionMapper
    public Response handleJaxRsNotAuthorized(NotAuthorizedException ex, UriInfo uriInfo) {
        return buildProblem(
                Response.Status.UNAUTHORIZED,
                "Non autenticato",
                "Autenticazione richiesta per accedere agli audit log.",
                uriInfo
        );
    }

    @ServerExceptionMapper
    public Response handleQuarkusForbidden(ForbiddenException ex, UriInfo uriInfo) {
        return buildProblem(
                Response.Status.FORBIDDEN,
                "Accesso negato",
                "Permessi insufficienti: richiesto ruolo ROLE_ADMIN.",
                uriInfo
        );
    }

    @ServerExceptionMapper
    public Response handleJaxRsForbidden(jakarta.ws.rs.ForbiddenException ex, UriInfo uriInfo) {
        return buildProblem(
                Response.Status.FORBIDDEN,
                "Accesso negato",
                "Permessi insufficienti: richiesto ruolo ROLE_ADMIN.",
                uriInfo
        );
    }

    @ServerExceptionMapper
    public Response handleAuditNotFound(AuditNotFoundException ex, UriInfo uriInfo) {
        return buildProblem(Response.Status.NOT_FOUND, "Audit log non trovato", ex.getMessage(), uriInfo);
    }

    @ServerExceptionMapper
    public Response handleBadRequest(IllegalArgumentException ex, UriInfo uriInfo) {
        return buildProblem(Response.Status.BAD_REQUEST, "Richiesta non valida", ex.getMessage(), uriInfo);
    }

    @ServerExceptionMapper
    public Response handleDateTimeParse(DateTimeParseException ex, UriInfo uriInfo) {
        return buildProblem(
                Response.Status.BAD_REQUEST,
                "Formato data/ora non valido",
                "Atteso timestamp ISO-8601 UTC (es. 2026-11-11T12:00:00Z)",
                uriInfo
        );
    }

    @ServerExceptionMapper
    public Response handleConstraintViolation(ConstraintViolationException ex, UriInfo uriInfo) {
        String detail = ex.getConstraintViolations()
                .stream()
                .map(ProblemExceptionMappers::formatViolation)
                .collect(Collectors.joining("; "));
        if (detail.isBlank()) {
            detail = "Parametri della richiesta non validi";
        }
        return buildProblem(Response.Status.BAD_REQUEST, "Validazione fallita", detail, uriInfo);
    }

    @ServerExceptionMapper
    public Response handleWebApplicationException(WebApplicationException ex, UriInfo uriInfo) {
        if (ex instanceof NotFoundException
                && (ex.getCause() instanceof IllegalArgumentException
                || ex.getCause() instanceof DateTimeParseException)) {
            return buildProblem(
                    Response.Status.BAD_REQUEST,
                    "Parametro non valido",
                    ex.getCause().getMessage(),
                    uriInfo
            );
        }
        int code = ex.getResponse() != null ? ex.getResponse().getStatus() : 500;
        Response.Status status = Response.Status.fromStatusCode(code);
        if (status == null) {
            status = Response.Status.INTERNAL_SERVER_ERROR;
        }
        String detail = (ex.getMessage() != null && !ex.getMessage().isBlank())
                ? ex.getMessage()
                : status.getReasonPhrase();
        return buildProblem(status, status.getReasonPhrase(), detail, uriInfo);
    }
}
