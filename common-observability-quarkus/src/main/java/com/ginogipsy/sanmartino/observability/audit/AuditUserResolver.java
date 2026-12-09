package com.ginogipsy.sanmartino.observability.audit;

/**
 * Risolve l'identita' dell'utente corrente per l'arricchimento degli eventi {@link Auditable}.
 */
@FunctionalInterface
public interface AuditUserResolver {

    AuditUser resolveUser();

    record AuditUser(String userId, String username) {
        public static final AuditUser ANONYMOUS = new AuditUser("anonymous", "anonymous");
    }
}
