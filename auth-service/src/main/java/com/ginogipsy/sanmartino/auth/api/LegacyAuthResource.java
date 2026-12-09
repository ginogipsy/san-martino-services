package com.ginogipsy.sanmartino.auth.api;

import com.ginogipsy.sanmartino.auth.api.generated.model.LoginRequest;
import com.ginogipsy.sanmartino.auth.api.generated.model.RefreshTokenRequest;
import com.ginogipsy.sanmartino.auth.api.generated.model.RegisterRequest;
import com.ginogipsy.sanmartino.observability.Logged;
import com.ginogipsy.sanmartino.observability.Masked;
import io.quarkus.security.Authenticated;
import io.smallrye.common.annotation.RunOnVirtualThread;
import jakarta.annotation.security.PermitAll;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * Adapter di compatibilita' Zero-Downtime per il vecchio prefisso {@code /api/auth}.
 *
 * <p>Delega integralmente a {@link AuthResource} ({@code /v1/auth}) durante la finestra
 * di transizione Strangler Fig dei client mobile/web gia' distribuiti.
 *
 * @deprecated Usare il contratto canonico OpenAPI {@code /v1/auth}.
 */
@Deprecated(since = "2.2.0", forRemoval = true)
@Path("/api/auth")
@Logged
@ApplicationScoped
@RunOnVirtualThread
public class LegacyAuthResource {

    private static final String PROBLEM_JSON = "application/problem+json";

    private final AuthResource authResource;

    @Inject
    public LegacyAuthResource(AuthResource authResource) {
        this.authResource = authResource;
    }

    @POST
    @Path("/login")
    @Masked
    @PermitAll
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces({MediaType.APPLICATION_JSON, PROBLEM_JSON})
    public Response login(@Valid @NotNull LoginRequest loginRequest) {
        return authResource.login(loginRequest);
    }

    @POST
    @Path("/register")
    @Masked
    @PermitAll
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces({MediaType.APPLICATION_JSON, PROBLEM_JSON})
    public Response register(@Valid @NotNull RegisterRequest registerRequest) {
        return authResource.register(registerRequest);
    }

    @POST
    @Path("/refresh")
    @Masked
    @PermitAll
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces({MediaType.APPLICATION_JSON, PROBLEM_JSON})
    public Response refreshToken(@Valid @NotNull RefreshTokenRequest refreshTokenRequest) {
        return authResource.refreshToken(refreshTokenRequest);
    }

    @GET
    @Path("/me")
    @Authenticated
    @Produces({MediaType.APPLICATION_JSON, PROBLEM_JSON})
    public Response getCurrentUser() {
        return authResource.getCurrentUser();
    }

    @POST
    @Path("/logout")
    @Authenticated
    @Produces(PROBLEM_JSON)
    public Response logout() {
        return authResource.logoutCurrentUser();
    }

    @POST
    @Path("/logout-user")
    @Authenticated
    @Produces(PROBLEM_JSON)
    public Response logoutUser(@QueryParam("userId") String userId) {
        String authenticatedUserId = authResource.resolveAuthenticatedSubject();
        if (userId != null && !userId.isBlank() && !authenticatedUserId.equals(userId)) {
            throw new ForbiddenException("Non puoi revocare la sessione di un altro utente");
        }
        return authResource.logoutCurrentUser();
    }

    @GET
    @Path("/users/lookup")
    @Authenticated
    @Produces({MediaType.APPLICATION_JSON, PROBLEM_JSON})
    public Response lookupUsers(
            @QueryParam("search") @DefaultValue("") String search,
            @QueryParam("limit") @Min(1) @Max(50) @DefaultValue("20") Integer limit
    ) {
        return authResource.lookupUsers(search, limit);
    }
}
