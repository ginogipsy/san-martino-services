package com.ginogipsy.sanmartino.observability.security;

import io.quarkus.security.identity.AuthenticationRequestContext;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.identity.SecurityIdentityAugmentor;
import io.quarkus.security.runtime.QuarkusSecurityIdentity;
import io.smallrye.mutiny.Uni;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.Locale;

/**
 * Normalizza i ruoli estratti dal token JWT/OIDC di Keycloak ({@code realm_access/roles})
 * aggiungendo il prefisso {@code ROLE_*} (es. {@code admin -> ROLE_ADMIN}), garantendo un'unica
 * fonte di verita' RBAC tra tutti i microservizi Quarkus ({@code auth-service}, {@code audit-service},
 * {@code stands-service}, {@code saga-orchestrator}) senza duplicazioni.
 */
@ApplicationScoped
public class KeycloakRoleAugmentor implements SecurityIdentityAugmentor {

    @Override
    public Uni<SecurityIdentity> augment(SecurityIdentity identity, AuthenticationRequestContext context) {
        if (identity.isAnonymous()) {
            return Uni.createFrom().item(identity);
        }
        QuarkusSecurityIdentity.Builder builder = QuarkusSecurityIdentity.builder(identity);
        for (String role : identity.getRoles()) {
            if (role != null && !role.isBlank()) {
                String normalized = role.trim().toUpperCase(Locale.ROOT);
                if (!normalized.startsWith("ROLE_")) {
                    builder.addRole("ROLE_" + normalized);
                }
            }
        }
        return Uni.createFrom().item(builder.build());
    }
}
