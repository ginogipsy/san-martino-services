package com.ginogipsy.sanmartino.auth.api;

import com.ginogipsy.sanmartino.auth.api.generated.model.TokenResponse;
import com.ginogipsy.sanmartino.auth.api.generated.model.UserLookupItem;
import com.ginogipsy.sanmartino.auth.component.CustomAuthenticationEntryPoint;
import com.ginogipsy.sanmartino.auth.configuration.SecurityConfig;
import com.ginogipsy.sanmartino.auth.exception.InvalidCredentialsException;
import com.ginogipsy.sanmartino.auth.exception.UserConflictException;
import com.ginogipsy.sanmartino.auth.service.AuthService;
import com.ginogipsy.sanmartino.auth.service.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest({AuthController.class, LegacyAuthController.class})
@Import({SecurityConfig.class, CustomAuthenticationEntryPoint.class, GlobalExceptionHandler.class})
class AuthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private UserService userService;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void loginOnV1ReturnsTokenResponse() throws Exception {
        TokenResponse token = new TokenResponse("jwt-access-123", "Bearer")
                .refreshToken("jwt-refresh-456")
                .expiresIn(300L);
        when(authService.login("mario", "secret123")).thenReturn(token);

        mockMvc.perform(post("/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"mario","password":"secret123"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.access_token").value("jwt-access-123"))
                .andExpect(jsonPath("$.refresh_token").value("jwt-refresh-456"))
                .andExpect(jsonPath("$.expires_in").value(300))
                .andExpect(jsonPath("$.token_type").value("Bearer"));
    }

    @Test
    void loginWithInvalidCredentialsReturnsRfc7807Problem() throws Exception {
        when(authService.login("mario", "wrong"))
                .thenThrow(new InvalidCredentialsException("Username o password non corretti"));

        mockMvc.perform(post("/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"mario","password":"wrong"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.detail").value("Username o password non corretti"))
                .andExpect(jsonPath("$.message").value("Username o password non corretti"));
    }

    @Test
    void registerCreatesUserAndReturns201TokenResponse() throws Exception {
        doNothing().when(userService).registerUser("nuovo", "nuovo@test.it", "secret123", "Mario", "Rossi");
        when(authService.login("nuovo", "secret123"))
                .thenReturn(new TokenResponse("new-jwt", "Bearer").refreshToken("new-ref").expiresIn(300L));

        mockMvc.perform(post("/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "nuovo",
                                  "email": "nuovo@test.it",
                                  "password": "secret123",
                                  "confirmPassword": "secret123",
                                  "firstName": "Mario",
                                  "lastName": "Rossi"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.access_token").value("new-jwt"));
    }

    @Test
    void registerConflictReturns409Problem() throws Exception {
        doThrow(new UserConflictException("Username o email già registrati"))
                .when(userService).registerUser("mario", "mario@test.it", "secret123", null, null);

        mockMvc.perform(post("/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "mario",
                                  "email": "mario@test.it",
                                  "password": "secret123"
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.detail").value("Username o email già registrati"));
    }

    @Test
    void meWithoutJwtReturns401Problem() throws Exception {
        mockMvc.perform(get("/v1/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void meWithJwtReturnsUserProfile() throws Exception {
        mockMvc.perform(get("/v1/auth/me")
                        .with(jwt()
                                .jwt(builder -> builder
                                        .subject("sub-123")
                                        .claim("preferred_username", "francesco")
                                        .claim("email", "francesco@arce.it")
                                        .claim("name", "Francesco Grossi"))
                                .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value("sub-123"))
                .andExpect(jsonPath("$.username").value("francesco"))
                .andExpect(jsonPath("$.email").value("francesco@arce.it"))
                .andExpect(jsonPath("$.displayName").value("Francesco Grossi"))
                .andExpect(jsonPath("$.roles[0]").value("ROLE_ADMIN"));
    }

    @Test
    void logoutWithJwtInvalidatesSessionAndReturns204() throws Exception {
        mockMvc.perform(post("/v1/auth/logout")
                        .with(jwt().jwt(builder -> builder.subject("sub-999"))))
                .andExpect(status().isNoContent());

        verify(authService).logoutUser("sub-999");
    }

    @Test
    void lookupUsersRequiresJwtAndReturnsCleanItems() throws Exception {
        when(userService.lookupUsers(eq("mar"), anyInt()))
                .thenReturn(List.of(new UserLookupItem("mario", "mario@arce.it", "Mario Rossi")));

        mockMvc.perform(get("/v1/auth/users/lookup")
                        .param("search", "mar")
                        .param("limit", "10")
                        .with(jwt().jwt(builder -> builder.subject("admin-1"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].username").value("mario"))
                .andExpect(jsonPath("$[0].displayName").value("Mario Rossi"));
    }

    @Test
    void legacyApiAuthLoginRemainsBackwardCompatible() throws Exception {
        when(authService.login("legacy", "pass123"))
                .thenReturn(new TokenResponse("legacy-jwt", "Bearer"));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"legacy","password":"pass123"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.access_token").value("legacy-jwt"));
    }
}
