package com.ginogipsy.sanmartino.auth.api;

import com.ginogipsy.sanmartino.auth.api.generated.model.Problem;
import com.ginogipsy.sanmartino.auth.exception.InvalidCredentialsException;
import com.ginogipsy.sanmartino.auth.exception.UserConflictException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import jakarta.ws.rs.NotAuthorizedException;
import jakarta.ws.rs.WebApplicationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.net.URI;
import java.util.stream.Collectors;

/**
 * Traduzione centralizzata delle eccezioni nel formato standard RFC 7807 ({@link Problem}).
 *
 * <p>Popola sia {@code detail} (standard RFC 7807) sia {@code message} per retrocompatibilita'
 * immediata con Web Panel e App Android.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static ResponseEntity<Problem> buildProblem(
            HttpStatus status,
            String title,
            String detail,
            HttpServletRequest request
    ) {
        Problem problem = new Problem(title, status.value())
                .type(URI.create("about:blank"))
                .detail(detail)
                .message(detail);
        if (request != null && request.getRequestURI() != null) {
            problem.instance(URI.create(request.getRequestURI()));
        }
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }

    @ExceptionHandler({InvalidCredentialsException.class, NotAuthorizedException.class})
    public ResponseEntity<Problem> handleUnauthorized(RuntimeException ex, HttpServletRequest request) {
        String detail = ex instanceof InvalidCredentialsException
                ? ex.getMessage()
                : "Credenziali non valide o sessione scaduta";
        return buildProblem(HttpStatus.UNAUTHORIZED, "Unauthorized", detail, request);
    }

    @ExceptionHandler(UserConflictException.class)
    public ResponseEntity<Problem> handleConflict(UserConflictException ex, HttpServletRequest request) {
        return buildProblem(HttpStatus.CONFLICT, "Conflict", ex.getMessage(), request);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Problem> handleBadRequest(IllegalArgumentException ex, HttpServletRequest request) {
        return buildProblem(HttpStatus.BAD_REQUEST, "Bad Request", ex.getMessage(), request);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Problem> handleValidation(MethodArgumentNotValidException ex, HttpServletRequest request) {
        String detail = ex.getBindingResult().getFieldErrors().stream()
                .map(FieldError::getDefaultMessage)
                .collect(Collectors.joining("; "));
        if (detail.isBlank()) {
            detail = "Dati di richiesta non validi";
        }
        return buildProblem(HttpStatus.BAD_REQUEST, "Validation Error", detail, request);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<Problem> handleConstraintViolation(
            ConstraintViolationException ex,
            HttpServletRequest request
    ) {
        return buildProblem(HttpStatus.BAD_REQUEST, "Validation Error", ex.getMessage(), request);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Problem> handleAccessDenied(AccessDeniedException ex, HttpServletRequest request) {
        return buildProblem(
                HttpStatus.FORBIDDEN,
                "Forbidden",
                "Non hai i permessi necessari per questa operazione",
                request
        );
    }

    @ExceptionHandler(WebApplicationException.class)
    public ResponseEntity<Problem> handleKeycloakException(WebApplicationException ex, HttpServletRequest request) {
        HttpStatus status = HttpStatus.resolve(ex.getResponse().getStatus());
        if (status == null) {
            status = HttpStatus.BAD_GATEWAY;
        }
        return buildProblem(
                status,
                status.getReasonPhrase(),
                "Errore durante l'operazione sul provider di identita'",
                request
        );
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Problem> handleServiceUnavailable(IllegalStateException ex, HttpServletRequest request) {
        return buildProblem(HttpStatus.SERVICE_UNAVAILABLE, "Service Unavailable", ex.getMessage(), request);
    }
}