package com.ginogipsy.sanmartino.auth.api;

import com.ginogipsy.sanmartino.auth.api.generated.AuthApi;
import com.ginogipsy.sanmartino.auth.api.generated.model.*;
import com.ginogipsy.sanmartino.auth.exception.InvalidCredentialsException;
import com.ginogipsy.sanmartino.auth.service.AuthService;
import com.ginogipsy.sanmartino.auth.service.UserService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Implementazione API-First del contratto {@code api/auth-api.yaml} su {@code /v1/auth}.
 *
 * <p>Costituisce il boundary BFF / Anti-Corruption Layer verso Keycloak, esponendo firme e DTO
 * identici a quelli che verranno mantenuti nella migrazione interna a Quarkus 3.40 LTS.
 */
@RestController
public class AuthController implements AuthApi {

    private final AuthService authService;
    private final UserService userService;

    public AuthController(AuthService authService, UserService userService) {
        this.authService = authService;
        this.userService = userService;
    }

    private static Jwt requireAuthenticatedJwt() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof Jwt jwt) {
            return jwt;
        }
        throw new InvalidCredentialsException("Non autenticato");
    }

    @Override
    public ResponseEntity<TokenResponse> login(LoginRequest loginRequest) {
        TokenResponse response = authService.login(loginRequest.getUsername(), loginRequest.getPassword());
        return ResponseEntity.ok(response);
    }

    @Override
    public ResponseEntity<TokenResponse> register(RegisterRequest registerRequest) {
        if (registerRequest.getConfirmPassword() != null
                && !registerRequest.getConfirmPassword().isBlank()
                && !registerRequest.getConfirmPassword().equals(registerRequest.getPassword())) {
            throw new IllegalArgumentException("Le password non coincidono");
        }
        userService.registerUser(
                registerRequest.getUsername(),
                registerRequest.getEmail(),
                registerRequest.getPassword(),
                registerRequest.getFirstName(),
                registerRequest.getLastName()
        );
        TokenResponse tokenResponse = authService.login(
                registerRequest.getUsername(),
                registerRequest.getPassword()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(tokenResponse);
    }

    @Override
    public ResponseEntity<TokenResponse> refreshToken(RefreshTokenRequest refreshTokenRequest) {
        TokenResponse response = authService.refreshToken(refreshTokenRequest.getRefreshToken());
        return ResponseEntity.ok(response);
    }

    @Override
    public ResponseEntity<UserProfile> getCurrentUser() {
        Jwt jwt = requireAuthenticatedJwt();
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();

        String subject = jwt.getSubject();
        String preferredUsername = jwt.getClaimAsString("preferred_username");
        String username = (preferredUsername != null && !preferredUsername.isBlank()) ? preferredUsername : subject;
        String email = jwt.getClaimAsString("email");
        String name = jwt.getClaimAsString("name");
        String displayName = (name != null && !name.isBlank()) ? name : username;

        List<String> roles = auth != null
                ? auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList()
                : List.of();

        UserProfile profile = new UserProfile(
                subject,
                username,
                email != null ? email : "",
                displayName
        ).roles(roles);

        return ResponseEntity.ok(profile);
    }

    @Override
    public ResponseEntity<Void> logoutCurrentUser() {
        Jwt jwt = requireAuthenticatedJwt();
        authService.logoutUser(jwt.getSubject());
        return ResponseEntity.noContent().build();
    }

    @Override
    public ResponseEntity<List<UserLookupItem>> lookupUsers(String search, Integer limit) {
        requireAuthenticatedJwt();
        int effectiveLimit = limit != null ? limit : 20;
        return ResponseEntity.ok(userService.lookupUsers(search, effectiveLimit));
    }
}