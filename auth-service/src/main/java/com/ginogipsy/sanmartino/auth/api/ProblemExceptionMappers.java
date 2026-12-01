package com.ginogipsy.sanmartino.auth.api;

import com.ginogipsy.sanmartino.auth.api.generated.model.Problem;
import com.ginogipsy.sanmartino.auth.exception.InvalidCredentialsException;
import com.ginogipsy.sanmartino.auth.exception.UserConflictException;
import io.quarkus.security.AuthenticationFailedException;
import io.quarkus.security.ForbiddenException;
import io.quarkus.security.UnauthorizedException;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.ws.rs.NotAuthorizedException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import org.jboss.logging.Logger;
import org.jboss.resteasy.reactive.server.ServerExceptionMapper;

import java.net.URI;
import java.util.stream.Collectors;

/**
 * Mappatura centralizzata delle eccezioni su formato standard <b>RFC 7807 Problem Details</b>
 * ({@code application/problem+json}) tramite {@link ServerExceptionMapper} di Quarkus REST.
 *
 * <p>A differenza di {@code @RestControllerAdvice} in Spring MVC, {@link ServerExceptionMapper}
 * viene indicizzato a build-time da Quarkus senza scansione reflection a runtime.
 */
@ApplicationScoped
public class ProblemExceptionMappers {

    private static final Logger LOG = Logger.getLogger(ProblemExceptionMappers.class);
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
        URI instance = uriInfo != null && uriInfo.getRequestUri() != null
                ? URI.create(uriInfo.getRequestUri().getPath())
                : null;
        Problem problem = new Problem()
                .type(ABOUT_BLANK)
                .title(title)
                .status(status.getStatusCode())
                .detail(safeDetail)
                .instance(instance)
                .message(safeDetail);
        return Response.status(status)
                .type(PROBLEM_MEDIA_TYPE)
                .entity(problem)
                .build();
    }

    @ServerExceptionMapper
    public Response handleInvalidCredentials(InvalidCredentialsException ex, UriInfo uriInfo) {
        return buildProblem(Response.Status.UNAUTHORIZED, "Credenziali non valide", ex.getMessage(), uriInfo);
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
                "Il token Bearer fornito non è valido o è scaduto.",
                uriInfo
        );
    }

    @ServerExceptionMapper
    public Response handleJaxRsNotAuthorized(NotAuthorizedException ex, UriInfo uriInfo) {
        return buildProblem(
                Response.Status.UNAUTHORIZED,
                "Non autenticato",
                "Autenticazione richiesta per accedere alla risorsa.",
                uriInfo
        );
    }

    @ServerExceptionMapper
    public Response handleQuarkusForbidden(ForbiddenException ex, UriInfo uriInfo) {
        String detail = (ex.getMessage() != null && !ex.getMessage().isBlank())
                ? ex.getMessage()
                : "Permessi insufficienti per eseguire l'operazione richiesta.";
        return buildProblem(Response.Status.FORBIDDEN, "Accesso negato", detail, uriInfo);
    }

    @ServerExceptionMapper
    public Response handleJaxRsForbidden(jakarta.ws.rs.ForbiddenException ex, UriInfo uriInfo) {
        String detail = (ex.getMessage() != null && !ex.getMessage().isBlank())
                ? ex.getMessage()
                : "Permessi insufficienti per eseguire l'operazione richiesta.";
        return buildProblem(Response.Status.FORBIDDEN, "Accesso negato", detail, uriInfo);
    }

    @ServerExceptionMapper
    public Response handleConflict(UserConflictException ex, UriInfo uriInfo) {
        return buildProblem(Response.Status.CONFLICT, "Utente già esistente", ex.getMessage(), uriInfo);
    }

    @ServerExceptionMapper
    public Response handleBadRequest(IllegalArgumentException ex, UriInfo uriInfo) {
        return buildProblem(Response.Status.BAD_REQUEST, "Richiesta non valida", ex.getMessage(), uriInfo);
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
    public Response handleServiceUnavailable(IllegalStateException ex, UriInfo uriInfo) {
        LOG.warnf("Servizio IAM temporaneamente non disponibile: %s", ex.getMessage());
        return buildProblem(
                Response.Status.SERVICE_UNAVAILABLE,
                "Servizio non disponibile",
                ex.getMessage(),
                uriInfo
        );
    }

    @ServerExceptionMapper
    public Response handleWebApplicationException(WebApplicationException ex, UriInfo uriInfo) {
        int code = ex.getResponse() != null ? ex.getResponse().getStatus() : 502;
        Response.Status status = Response.Status.fromStatusCode(code);
        if (status == null) {
            status = Response.Status.BAD_GATEWAY;
        }
        String detail = (ex.getMessage() != null && !ex.getMessage().isBlank())
                ? ex.getMessage()
                : status.getReasonPhrase();
        return buildProblem(status, status.getReasonPhrase(), detail, uriInfo);
    }
}
