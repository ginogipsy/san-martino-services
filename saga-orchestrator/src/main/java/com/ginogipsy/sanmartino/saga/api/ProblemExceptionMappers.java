package com.ginogipsy.sanmartino.saga.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.ginogipsy.sanmartino.saga.api.generated.model.Problem;
import com.ginogipsy.sanmartino.saga.service.SagaNotFoundException;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.validation.ConstraintViolationException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import org.jboss.resteasy.reactive.server.ServerExceptionMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.stream.Collectors;

/**
 * Mapping centralizzato delle eccezioni nel formato standard <b>RFC 7807 Problem Details</b>
 * ({@code application/problem+json}).
 */
@ApplicationScoped
public class ProblemExceptionMappers {

    private static final Logger LOG = LoggerFactory.getLogger(ProblemExceptionMappers.class);
    private static final String PROBLEM_JSON = "application/problem+json";

    private static Response buildProblem(
            Response.Status status,
            String type,
            String title,
            String detail
    ) {
        Problem problem = new Problem()
                .type(type)
                .title(title)
                .status(status.getStatusCode())
                .detail(detail);
        return Response.status(status)
                .type(PROBLEM_JSON)
                .entity(problem)
                .build();
    }

    @ServerExceptionMapper
    public Response mapSagaNotFound(SagaNotFoundException ex) {
        return buildProblem(
                Response.Status.NOT_FOUND,
                "about:blank",
                "Saga not found",
                ex.getMessage()
        );
    }

    @ServerExceptionMapper
    public Response mapConstraintViolation(ConstraintViolationException ex) {
        String detail = ex.getConstraintViolations().stream()
                .map(v -> v.getPropertyPath() + ": " + v.getMessage())
                .collect(Collectors.joining("; "));
        return buildProblem(
                Response.Status.BAD_REQUEST,
                "https://sanmartino.local/problems/validation-error",
                "Validation error",
                detail.isBlank() ? "Invalid request payload" : detail
        );
    }

    @ServerExceptionMapper
    public Response mapIllegalArgument(IllegalArgumentException ex) {
        return buildProblem(
                Response.Status.BAD_REQUEST,
                "https://sanmartino.local/problems/invalid-argument",
                "Invalid request",
                ex.getMessage()
        );
    }

    @ServerExceptionMapper
    public Response mapJsonProcessing(JsonProcessingException ex) {
        return buildProblem(
                Response.Status.BAD_REQUEST,
                "https://sanmartino.local/problems/malformed-json",
                "Malformed JSON payload",
                "Unable to parse request JSON payload"
        );
    }

    @ServerExceptionMapper
    public Response mapWebApplication(WebApplicationException ex) {
        int code = ex.getResponse() != null
                ? ex.getResponse().getStatus()
                : Response.Status.INTERNAL_SERVER_ERROR.getStatusCode();
        Response.Status status = Response.Status.fromStatusCode(code);
        String title = status != null ? status.getReasonPhrase() : "HTTP Error " + code;
        return Response.status(code)
                .type(PROBLEM_JSON)
                .entity(new Problem()
                        .type("about:blank")
                        .title(title)
                        .status(code)
                        .detail(ex.getMessage()))
                .build();
    }

    @ServerExceptionMapper
    public Response mapUnexpected(Throwable ex) {
        LOG.error("Unhandled exception in saga-orchestrator", ex);
        return buildProblem(
                Response.Status.INTERNAL_SERVER_ERROR,
                "about:blank",
                "Internal Server Error",
                "An unexpected internal error occurred"
        );
    }
}
