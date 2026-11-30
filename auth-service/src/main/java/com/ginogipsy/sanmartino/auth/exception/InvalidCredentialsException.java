package com.ginogipsy.sanmartino.auth.exception;

/**
 * Lanciata quando credenziali o refresh token OIDC vengono rifiutati da Keycloak (HTTP 401).
 */
public class InvalidCredentialsException extends RuntimeException {

    public InvalidCredentialsException(String message) {
        super(message);
    }

    public InvalidCredentialsException(String message, Throwable cause) {
        super(message, cause);
    }
}
