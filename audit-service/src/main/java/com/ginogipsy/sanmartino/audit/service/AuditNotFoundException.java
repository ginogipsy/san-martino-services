package com.ginogipsy.sanmartino.audit.service;

import java.io.Serial;

public class AuditNotFoundException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    public AuditNotFoundException(String id) {
        super("Audit log non trovato: " + id);
    }
}
