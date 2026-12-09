package com.ginogipsy.sanmartino.observability.audit;

import io.quarkus.arc.Arc;
import io.quarkus.arc.DefaultBean;
import io.quarkus.arc.ManagedContext;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import org.eclipse.microprofile.jwt.JsonWebToken;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.security.Principal;

/**
 * Risolve l'autore dell'evento {@link Auditable} interrogando {@link SecurityIdentity} e
 * {@link JsonWebToken} di Quarkus Security / OIDC.
 *
 * <p>Verifica preventivamente che il contesto {@code @RequestScoped} di {@code ArC} sia attivo:
 * in questo modo metodi {@code @Auditable} invocati fuori da una richiesta HTTP (es. job schedulati,
 * startup seed o consumer Kafka) degradano in sicurezza su {@link AuditUser#ANONYMOUS} senza
 * sollevare {@code ContextNotActiveException}.
 */
@ApplicationScoped
@DefaultBean
public class QuarkusSecurityAuditUserResolver implements AuditUserResolver {

    private static final Logger LOG = LoggerFactory.getLogger(QuarkusSecurityAuditUserResolver.class);

    private final Instance<SecurityIdentity> securityIdentityInstance;

    @Inject
    public QuarkusSecurityAuditUserResolver(Instance<SecurityIdentity> securityIdentityInstance) {
        this.securityIdentityInstance = securityIdentityInstance;
    }

    private static String claimAsString(JsonWebToken jwt, String claimName) {
        Object claim = jwt.getClaim(claimName);
        return claim instanceof String s ? s : null;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return "";
    }

    @Override
    public AuditUser resolveUser() {
        try {
            var container = Arc.container();
            if (container == null) {
                return AuditUser.ANONYMOUS;
            }
            ManagedContext requestContext = container.requestContext();
            if (requestContext == null || !requestContext.isActive() || !securityIdentityInstance.isResolvable()) {
                return AuditUser.ANONYMOUS;
            }

            SecurityIdentity identity = securityIdentityInstance.get();
            if (identity == null || identity.isAnonymous()) {
                return AuditUser.ANONYMOUS;
            }

            Principal principal = identity.getPrincipal();
            if (principal instanceof JsonWebToken jwt && jwt.getRawToken() != null) {
                String sub = firstNonBlank(jwt.getSubject(), jwt.getName());
                String username = firstNonBlank(
                        claimAsString(jwt, "preferred_username"),
                        claimAsString(jwt, "username"),
                        jwt.getName(),
                        sub
                );
                if (!sub.isBlank() || !username.isBlank()) {
                    return new AuditUser(
                            !sub.isBlank() ? sub : username,
                            !username.isBlank() ? username : sub
                    );
                }
            }

            if (principal != null && principal.getName() != null && !principal.getName().isBlank()) {
                String name = principal.getName();
                return new AuditUser(name, name);
            }
        } catch (RuntimeException ex) {
            LOG.trace("Impossibile risolvere SecurityIdentity per evento di audit: {}", ex.getMessage());
        }
        return AuditUser.ANONYMOUS;
    }
}
