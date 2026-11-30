package com.ginogipsy.sanmartino.auth.exception;

/**
 * Lanciata quando username o email risultano gia' registrati sul realm OIDC (HTTP 409).
 */
public class UserConflictException extends RuntimeException {

    public UserConflictException(String message) {
        super(message);
    }
}
