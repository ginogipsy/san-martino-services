package com.ginogipsy.sanmartino.auth.api;

import com.ginogipsy.sanmartino.auth.api.generated.model.TokenResponse;
import com.ginogipsy.sanmartino.auth.api.generated.model.UserLookupItem;
import com.ginogipsy.sanmartino.auth.exception.InvalidCredentialsException;
import com.ginogipsy.sanmartino.auth.exception.UserConflictException;
import com.ginogipsy.sanmartino.auth.observability.ObservabilityHeadersFilter;
import com.ginogipsy.sanmartino.auth.service.AuthService;
import com.ginogipsy.sanmartino.auth.service.UserService;
import io.quarkus.test.InjectMock;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import io.quarkus.test.security.oidc.Claim;
import io.quarkus.test.security.oidc.OidcSecurity;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;
import static org.hamcrest.Matchers.contains;
import static org.mockito.Mockito.*;

@QuarkusTest
class AuthResourceTest {

    @InjectMock
    AuthService authService;

    @InjectMock
    UserService userService;

    @Test
    void login_returns200WithTokenResponseAndEchoesCorrelationId() {
        TokenResponse token = new TokenResponse()
                .accessToken("jwt-access-123")
                .tokenType("Bearer")
                .refreshToken("jwt-refresh-456")
                .expiresIn(300L);
        when(authService.login("mario.rossi", "secret123")).thenReturn(token);

        given()
                .contentType(ContentType.JSON)
                .header(ObservabilityHeadersFilter.CORRELATION_ID_HEADER, "corr-quarkus-001")
                .body("""
                        {
                          "username": "mario.rossi",
                          "password": "secret123"
                        }
                        """)
                .when()
                .post("/v1/auth/login")
                .then()
                .statusCode(200)
                .header(ObservabilityHeadersFilter.CORRELATION_ID_HEADER, equalTo("corr-quarkus-001"))
                .body("access_token", equalTo("jwt-access-123"))
                .body("token_type", equalTo("Bearer"))
                .body("refresh_token", equalTo("jwt-refresh-456"))
                .body("expires_in", equalTo(300));
    }

    @Test
    void login_withInvalidCredentials_returns401ProblemJson() {
        when(authService.login("mario.rossi", "wrong"))
                .thenThrow(new InvalidCredentialsException("Username o password non corretti"));

        given()
                .contentType(ContentType.JSON)
                .body("""
                        {
                          "username": "mario.rossi",
                          "password": "wrong"
                        }
                        """)
                .when()
                .post("/v1/auth/login")
                .then()
                .statusCode(401)
                .contentType(containsString("application/problem+json"))
                .body("status", equalTo(401))
                .body("title", equalTo("Credenziali non valide"))
                .body("detail", equalTo("Username o password non corretti"));
    }

    @Test
    void register_createsUserAndReturns201WithTokens() {
        doNothing().when(userService).registerUser(
                "giulia.verdi",
                "giulia@example.com",
                "password123",
                "Giulia",
                "Verdi"
        );
        when(authService.login("giulia.verdi", "password123"))
                .thenReturn(new TokenResponse()
                        .accessToken("new-user-jwt")
                        .tokenType("Bearer")
                        .refreshToken("new-user-refresh")
                        .expiresIn(300L));

        given()
                .contentType(ContentType.JSON)
                .body("""
                        {
                          "username": "giulia.verdi",
                          "email": "giulia@example.com",
                          "password": "password123",
                          "confirmPassword": "password123",
                          "firstName": "Giulia",
                          "lastName": "Verdi"
                        }
                        """)
                .when()
                .post("/v1/auth/register")
                .then()
                .statusCode(201)
                .body("access_token", equalTo("new-user-jwt"))
                .body("token_type", equalTo("Bearer"));
    }

    @Test
    void register_whenUserAlreadyExists_returns409ProblemJson() {
        doThrow(new UserConflictException("Username o email già registrati"))
                .when(userService)
                .registerUser("mario.rossi", "mario@example.com", "password123", null, null);

        given()
                .contentType(ContentType.JSON)
                .body("""
                        {
                          "username": "mario.rossi",
                          "email": "mario@example.com",
                          "password": "password123"
                        }
                        """)
                .when()
                .post("/v1/auth/register")
                .then()
                .statusCode(409)
                .contentType(containsString("application/problem+json"))
                .body("status", equalTo(409))
                .body("detail", equalTo("Username o email già registrati"));
    }

    @Test
    void register_withPasswordMismatch_returns400ProblemJson() {
        given()
                .contentType(ContentType.JSON)
                .body("""
                        {
                          "username": "nuovo.utente",
                          "email": "nuovo@example.com",
                          "password": "password123",
                          "confirmPassword": "password999"
                        }
                        """)
                .when()
                .post("/v1/auth/register")
                .then()
                .statusCode(400)
                .contentType(containsString("application/problem+json"))
                .body("status", equalTo(400))
                .body("detail", equalTo("Le password non coincidono"));
    }

    @Test
    void refresh_returns200WithRenewedTokens() {
        when(authService.refreshToken("refresh-old"))
                .thenReturn(new TokenResponse()
                        .accessToken("jwt-renewed")
                        .tokenType("Bearer")
                        .refreshToken("refresh-new")
                        .expiresIn(300L));

        given()
                .contentType(ContentType.JSON)
                .body("""
                        {
                          "refreshToken": "refresh-old"
                        }
                        """)
                .when()
                .post("/v1/auth/refresh")
                .then()
                .statusCode(200)
                .body("access_token", equalTo("jwt-renewed"))
                .body("refresh_token", equalTo("refresh-new"));
    }

    @Test
    void me_whenUnauthenticated_returns401ProblemJson() {
        given()
                .when()
                .get("/v1/auth/me")
                .then()
                .statusCode(401)
                .contentType(containsString("application/problem+json"))
                .header(ObservabilityHeadersFilter.CORRELATION_ID_HEADER, notNullValue())
                .body("status", equalTo(401));
    }

    @Test
    @TestSecurity(
            user = "mario.rossi",
            roles = {"admin", "ROLE_USER"},
            augmentors = com.ginogipsy.sanmartino.auth.security.KeycloakRoleAugmentor.class
    )
    @OidcSecurity(claims = {
            @Claim(key = "sub", value = "kc-uuid-001"),
            @Claim(key = "preferred_username", value = "mario.rossi"),
            @Claim(key = "email", value = "mario.rossi@sanmartino.it"),
            @Claim(key = "name", value = "Mario Rossi")
    })
    void me_whenAuthenticated_returnsNormalizedProfileAndRoles() {
        given()
                .when()
                .get("/v1/auth/me")
                .then()
                .statusCode(200)
                .body("userId", equalTo("kc-uuid-001"))
                .body("username", equalTo("mario.rossi"))
                .body("email", equalTo("mario.rossi@sanmartino.it"))
                .body("displayName", equalTo("Mario Rossi"))
                .body("roles", contains("ROLE_ADMIN", "ROLE_USER"));
    }

    @Test
    @TestSecurity(user = "kc-uuid-001", roles = {"USER"})
    @OidcSecurity(claims = {
            @Claim(key = "sub", value = "kc-uuid-001")
    })
    void logout_whenAuthenticated_revokesSessionAndReturns204() {
        doNothing().when(authService).logoutUser("kc-uuid-001");

        given()
                .when()
                .post("/v1/auth/logout")
                .then()
                .statusCode(204);

        verify(authService).logoutUser("kc-uuid-001");
    }

    @Test
    @TestSecurity(user = "admin", roles = {"ADMIN"})
    void lookupUsers_whenAuthenticated_returnsCleanDtoList() {
        when(userService.lookupUsers("mario", 10)).thenReturn(List.of(
                new UserLookupItem()
                        .username("mario.rossi")
                        .email("mario@sanmartino.it")
                        .displayName("Mario Rossi")
        ));

        given()
                .queryParam("search", "mario")
                .queryParam("limit", 10)
                .when()
                .get("/v1/auth/users/lookup")
                .then()
                .statusCode(200)
                .body("$", hasSize(1))
                .body("[0].username", equalTo("mario.rossi"))
                .body("[0].displayName", equalTo("Mario Rossi"));
    }

    @Test
    void legacyLoginAdapter_delegatesToCanonicalResource() {
        when(authService.login("mario.rossi", "secret123"))
                .thenReturn(new TokenResponse().accessToken("legacy-compat-jwt").tokenType("Bearer"));

        given()
                .contentType(ContentType.JSON)
                .body("""
                        {
                          "username": "mario.rossi",
                          "password": "secret123"
                        }
                        """)
                .when()
                .post("/api/auth/login")
                .then()
                .statusCode(200)
                .body("access_token", equalTo("legacy-compat-jwt"));
    }

    @Test
    @TestSecurity(user = "kc-uuid-001", roles = {"USER"})
    @OidcSecurity(claims = {
            @Claim(key = "sub", value = "kc-uuid-001")
    })
    void legacyLogoutUser_blocksHorizontalPrivilegeEscalation() {
        given()
                .queryParam("userId", "victim-uuid-999")
                .when()
                .post("/api/auth/logout-user")
                .then()
                .statusCode(403)
                .contentType(containsString("application/problem+json"))
                .body("status", equalTo(403));
    }

    @Test
    void cloudNativeProbesAndPrometheusMetrics_areExposed() {
        given()
                .when()
                .get("/q/health/live")
                .then()
                .statusCode(200)
                .body("status", equalTo("UP"));

        given()
                .when()
                .get("/q/health/ready")
                .then()
                .statusCode(200)
                .body("status", equalTo("UP"));

        given()
                .when()
                .get("/q/metrics")
                .then()
                .statusCode(200)
                .body(containsString("application=\"auth-service\""));
    }
}
