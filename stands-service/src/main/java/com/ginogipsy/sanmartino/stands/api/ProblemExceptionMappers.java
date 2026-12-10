package com.ginogipsy.sanmartino.stands.api;

import com.ginogipsy.sanmartino.stands.api.generated.model.Problem;
import com.ginogipsy.sanmartino.stands.service.*;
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
        Problem problem = new Problem()
                .type(ABOUT_BLANK)
                .title(title)
                .status(status.getStatusCode())
                .detail(safeDetail)
                .instance(instance);
        return Response.status(status)
                .type(PROBLEM_MEDIA_TYPE)
                .entity(problem)
                .build();
    }

    @ServerExceptionMapper
    public Response handleStandNotFound(StandNotFoundException ex, UriInfo uriInfo) {
        return buildProblem(Response.Status.NOT_FOUND, "Stand not found", ex.getMessage(), uriInfo);
    }

    @ServerExceptionMapper
    public Response handleMenuItemNotFound(MenuItemNotFoundException ex, UriInfo uriInfo) {
        return buildProblem(Response.Status.NOT_FOUND, "Menu item not found", ex.getMessage(), uriInfo);
    }

    @ServerExceptionMapper
    public Response handleOwnerNotFound(OwnerNotFoundException ex, UriInfo uriInfo) {
        return buildProblem(Response.Status.NOT_FOUND, "Owner not found", ex.getMessage(), uriInfo);
    }

    @ServerExceptionMapper
    public Response handleReviewNotFound(ReviewNotFoundException ex, UriInfo uriInfo) {
        return buildProblem(Response.Status.NOT_FOUND, "Review not found", ex.getMessage(), uriInfo);
    }

    @ServerExceptionMapper
    public Response handleStandAccessDenied(StandAccessDeniedException ex, UriInfo uriInfo) {
        return buildProblem(Response.Status.FORBIDDEN, "Access denied for stand station", ex.getMessage(), uriInfo);
    }

    @ServerExceptionMapper
    public Response handleStandKeypadValidation(StandKeypadValidationException ex, UriInfo uriInfo) {
        return buildProblem(Response.Status.BAD_REQUEST, "Invalid keypad or order operation", ex.getMessage(), uriInfo);
    }

    @ServerExceptionMapper
    public Response handleUnauthorized(UnauthorizedException ex, UriInfo uriInfo) {
        return buildProblem(
                Response.Status.UNAUTHORIZED,
                "Unauthorized",
                "Autenticazione richiesta o token Bearer mancante.",
                uriInfo
        );
    }

    @ServerExceptionMapper
    public Response handleAuthenticationFailed(AuthenticationFailedException ex, UriInfo uriInfo) {
        return buildProblem(
                Response.Status.UNAUTHORIZED,
                "Invalid token",
                "Il token Bearer fornito non è valido o è scaduto.",
                uriInfo
        );
    }

    @ServerExceptionMapper
    public Response handleJaxRsNotAuthorized(NotAuthorizedException ex, UriInfo uriInfo) {
        return buildProblem(
                Response.Status.UNAUTHORIZED,
                "Unauthorized",
                "Autenticazione richiesta per accedere alla risorsa.",
                uriInfo
        );
    }

    @ServerExceptionMapper
    public Response handleQuarkusForbidden(ForbiddenException ex, UriInfo uriInfo) {
        return buildProblem(
                Response.Status.FORBIDDEN,
                "Forbidden",
                "Permessi insufficienti per eseguire questa operazione.",
                uriInfo
        );
    }

    @ServerExceptionMapper
    public Response handleJaxRsForbidden(jakarta.ws.rs.ForbiddenException ex, UriInfo uriInfo) {
        return buildProblem(
                Response.Status.FORBIDDEN,
                "Forbidden",
                "Permessi insufficienti per eseguire questa operazione.",
                uriInfo
        );
    }

    @ServerExceptionMapper
    public Response handleBadRequest(IllegalArgumentException ex, UriInfo uriInfo) {
        return buildProblem(Response.Status.BAD_REQUEST, "Bad Request", ex.getMessage(), uriInfo);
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
        return buildProblem(Response.Status.BAD_REQUEST, "Validation failed", detail, uriInfo);
    }

    @ServerExceptionMapper
    public Response handleWebApplicationException(WebApplicationException ex, UriInfo uriInfo) {
        if (ex instanceof NotFoundException && ex.getCause() instanceof IllegalArgumentException) {
            return buildProblem(
                    Response.Status.BAD_REQUEST,
                    "Invalid parameter",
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
