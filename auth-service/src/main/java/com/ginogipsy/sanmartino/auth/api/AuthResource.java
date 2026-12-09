package com.ginogipsy.sanmartino.auth.api;

import com.ginogipsy.sanmartino.auth.api.generated.AuthApi;
import com.ginogipsy.sanmartino.auth.api.generated.model.*;
import com.ginogipsy.sanmartino.auth.exception.InvalidCredentialsException;
import com.ginogipsy.sanmartino.auth.service.AuthService;
import com.ginogipsy.sanmartino.auth.service.UserService;
import com.ginogipsy.sanmartino.observability.Logged;
import com.ginogipsy.sanmartino.observability.Masked;
import io.quarkus.security.Authenticated;
import io.quarkus.security.identity.SecurityIdentity;
import io.smallrye.common.annotation.RunOnVirtualThread;
import jakarta.annotation.security.PermitAll;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.jwt.JsonWebToken;

import java.util.List;

/**
 * Risorsa Jakarta REST canonica ({@code /v1/auth}) su Quarkus 3.40 LTS.
 *
 * <p>Implementa il contratto API-First {@link AuthApi} generato da {@code api/auth-api.yaml}
 * ed esegue i metodi bloccanti verso Keycloak su <b>Java 25 Virtual Threads</b>
 * ({@link RunOnVirtualThread}), liberando gli event-loop thread di Eclipse Vert.x.
 */
@Path("/v1/auth")
@Logged
@ApplicationScoped
@RunOnVirtualThread
public class AuthResource implements AuthApi {

    private final AuthService authService;
    private final UserService userService;
    private final SecurityIdentity securityIdentity;
    private final JsonWebToken jwt;

    @Inject
    public AuthResource(
            AuthService authService,
            UserService userService,
            SecurityIdentity securityIdentity,
            JsonWebToken jwt
    ) {
        this.authService = authService;
        this.userService = userService;
        this.securityIdentity = securityIdentity;
        this.jwt = jwt;
    }

    private static String toRoleAuthority(String role) {
        String normalized = role.trim().toUpperCase(java.util.Locale.ROOT);
        return normalized.startsWith("ROLE_") ? normalized : "ROLE_" + normalized;
    }

    private static String firstNonBlank(String... candidates) {
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank()) {
                return candidate;
            }
        }
        return "";
    }

    @Override
    @Masked
    @PermitAll
    public Response login(@Valid @NotNull LoginRequest loginRequest) {
        TokenResponse token = authService.login(loginRequest.getUsername(), loginRequest.getPassword());
        return Response.ok(token).build();
    }

    @Override
    @Masked
    @PermitAll
    public Response register(@Valid @NotNull RegisterRequest registerRequest) {
        if (registerRequest.getConfirmPassword() != null
                && !registerRequest.getConfirmPassword().isBlank()
                && !registerRequest.getPassword().equals(registerRequest.getConfirmPassword())) {
            throw new IllegalArgumentException("Le password non coincidono");
        }

        userService.registerUser(
                registerRequest.getUsername(),
                registerRequest.getEmail(),
                registerRequest.getPassword(),
                registerRequest.getFirstName(),
                registerRequest.getLastName()
        );

        TokenResponse token = authService.login(
                registerRequest.getUsername().trim(),
                registerRequest.getPassword()
        );
        return Response.status(Response.Status.CREATED).entity(token).build();
    }

    @Override
    @Masked
    @PermitAll
    public Response refreshToken(@Valid @NotNull RefreshTokenRequest refreshTokenRequest) {
        TokenResponse token = authService.refreshToken(refreshTokenRequest.getRefreshToken());
        return Response.ok(token).build();
    }

    @Override
    @Authenticated
    public Response getCurrentUser() {
        String userId = resolveAuthenticatedSubject();
        String principalName = securityIdentity.getPrincipal() != null
                ? securityIdentity.getPrincipal().getName()
                : "";
        String username = firstNonBlank(resolveClaim("preferred_username"), principalName, userId);
        String email = firstNonBlank(resolveClaim("email"), "");
        String displayName = firstNonBlank(resolveClaim("name"), username);
        List<String> roles = securityIdentity.getRoles()
                .stream()
                .filter(role -> role != null && !role.isBlank())
                .map(AuthResource::toRoleAuthority)
                .distinct()
                .sorted()
                .toList();

        UserProfile profile = new UserProfile()
                .userId(userId)
                .username(username)
                .email(email)
                .displayName(displayName)
                .roles(roles);
        return Response.ok(profile).build();
    }

    @Override
    @Authenticated
    public Response logoutCurrentUser() {
        String userId = resolveAuthenticatedSubject();
        authService.logoutUser(userId);
        return Response.noContent().build();
    }

    @Override
    @Authenticated
    public Response lookupUsers(String search, @Min(1) @Max(50) Integer limit) {
        int effectiveLimit = limit != null ? limit : 20;
        List<UserLookupItem> users = userService.lookupUsers(search, effectiveLimit);
        return Response.ok(users).build();
    }

    String resolveAuthenticatedSubject() {
        if (securityIdentity == null || securityIdentity.isAnonymous()) {
            throw new InvalidCredentialsException("Utente non autenticato");
        }
        String jwtSub = safeJwtSubject();
        String principalName = securityIdentity.getPrincipal() != null
                ? securityIdentity.getPrincipal().getName()
                : null;
        String subject = firstNonBlank(jwtSub, principalName);
        if (subject.isBlank()) {
            throw new InvalidCredentialsException("Utente non autenticato");
        }
        return subject;
    }

    private String safeJwtSubject() {
        try {
            return jwt != null ? jwt.getSubject() : null;
        } catch (Exception _) {
            return null;
        }
    }

    private String resolveClaim(String claimName) {
        try {
            if (jwt == null || jwt.getClaimNames() == null || !jwt.getClaimNames().contains(claimName)) {
                return null;
            }
            Object raw = jwt.getClaim(claimName);
            return raw != null ? raw.toString() : null;
        } catch (Exception _) {
            return null;
        }
    }
}
