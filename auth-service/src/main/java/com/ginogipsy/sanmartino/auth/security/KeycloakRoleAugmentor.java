package com.ginogipsy.sanmartino.auth.security;

import io.quarkus.security.identity.AuthenticationRequestContext;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.identity.SecurityIdentityAugmentor;
import io.quarkus.security.runtime.QuarkusSecurityIdentity;
import io.smallrye.mutiny.Uni;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.Locale;

/**
 * Normalizza i ruoli estratti dal token OIDC di Keycloak aggiungendo il prefisso {@code ROLE_*}
 * (es. {@code ADMIN -> ROLE_ADMIN}), garantendo piena coerenza con il resto dell'ecosistema
 * ({@code UserProfile.roles}, Web Panel e altri microservizi).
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
