package com.ginogipsy.sanmartino.auth.api;

import com.ginogipsy.sanmartino.auth.api.generated.model.*;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Adapter retrocompatibile su {@code /api/auth} per transizione zero-downtime (Strangler Fig).
 *
 * <p>Consente a eventuali client mobile Android non ancora aggiornati di continuare ad autenticarsi
 * mentre tutti i client attuali (Web Panel e Android v2.2+) usano il contratto standard {@code /v1/auth}.
 *
 * @deprecated Usare {@code /v1/auth/**} ({@link AuthController}). Rimozione prevista in {@code v3.0.0}.
 */
@Deprecated(since = "2.2.0", forRemoval = true)
@RestController
@RequestMapping("/api/auth")
public class LegacyAuthController {

    private final AuthController authController;

    public LegacyAuthController(AuthController authController) {
        this.authController = authController;
    }

    @PostMapping("/login")
    public ResponseEntity<TokenResponse> login(@Valid @RequestBody LoginRequest request) {
        return authController.login(request);
    }

    @PostMapping("/register")
    public ResponseEntity<TokenResponse> register(@Valid @RequestBody RegisterRequest request) {
        return authController.register(request);
    }

    @PostMapping("/refresh")
    public ResponseEntity<TokenResponse> refresh(@Valid @RequestBody RefreshTokenRequest request) {
        return authController.refreshToken(request);
    }

    @GetMapping("/me")
    public ResponseEntity<UserProfile> me() {
        return authController.getCurrentUser();
    }

    @PostMapping({"/logout", "/logout-user"})
    public ResponseEntity<Void> logout() {
        return authController.logoutCurrentUser();
    }

    @GetMapping("/users/lookup")
    public ResponseEntity<List<UserLookupItem>> lookupUsers(
            @RequestParam(required = false, defaultValue = "") String search,
            @RequestParam(required = false, defaultValue = "20") Integer limit
    ) {
        return authController.lookupUsers(search, limit);
    }
}
