package com.ginogipsy.sanmartino.auth.client;

import com.ginogipsy.sanmartino.auth.api.generated.model.TokenResponse;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

/**
 * Client HTTP dichiarativo (MicroProfile REST Client) verso il Token Endpoint OIDC di Keycloak.
 *
 * <p>Sostituisce sia l'istanziazione ad ogni richiesta di {@code KeycloakBuilder} in password grant
 * sia l'uso imperativo di {@code RestClient}/{@code RestTemplate}: Quarkus genera l'implementazione
 * a <em>build-time</em> (zero reflection) e riutilizza un unico connection pool Vert.x condiviso.
 */
@Path("/realms/{realm}/protocol/openid-connect/token")
@RegisterRestClient(configKey = "keycloak-oidc")
public interface KeycloakOidcTokenClient {

    @POST
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.APPLICATION_JSON)
    TokenResponse exchangePassword(
            @PathParam("realm") String realm,
            @FormParam("grant_type") String grantType,
            @FormParam("client_id") String clientId,
            @FormParam("client_secret") String clientSecret,
            @FormParam("username") String username,
            @FormParam("password") String password
    );

    @POST
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.APPLICATION_JSON)
    TokenResponse refreshToken(
            @PathParam("realm") String realm,
            @FormParam("grant_type") String grantType,
            @FormParam("client_id") String clientId,
            @FormParam("client_secret") String clientSecret,
            @FormParam("refresh_token") String refreshToken
    );
}
