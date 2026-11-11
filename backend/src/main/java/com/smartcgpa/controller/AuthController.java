package com.smartcgpa.controller;

import com.smartcgpa.dto.*;
import com.smartcgpa.exception.EmailDeliveryException;
import com.smartcgpa.exception.RateLimitException;
import com.smartcgpa.security.ClientIpRateLimiter;
import com.smartcgpa.service.AuthService;
import com.smartcgpa.service.PasswordResetService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(AuthController.class);

    private final AuthService authService;
    private final PasswordResetService passwordResetService;
    private final ClientIpRateLimiter clientIpRateLimiter;
    private final com.smartcgpa.security.ClientIpResolver clientIpResolver;

    public AuthController(AuthService authService,
                          PasswordResetService passwordResetService,
                          ClientIpRateLimiter clientIpRateLimiter,
                          com.smartcgpa.security.ClientIpResolver clientIpResolver) {
        this.authService = authService;
        this.passwordResetService = passwordResetService;
        this.clientIpRateLimiter = clientIpRateLimiter;
        this.clientIpResolver = clientIpResolver;
    }

    @PostMapping("/register")
    public ResponseEntity<AuthResponse> register(@Valid @RequestBody RegisterRequest request) {
        AuthResponse response = authService.register(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        AuthResponse response = authService.login(request);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/google")
    public ResponseEntity<AuthResponse> googleLogin(@Valid @RequestBody GoogleAuthRequest request) {
        AuthResponse response = authService.authenticateGoogle(request);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<?> forgotPassword(@Valid @RequestBody ForgotPasswordRequest request,
                                            HttpServletRequest httpRequest) {
        try {
            String clientIp = clientIpResolver.resolveClientIp(httpRequest);
            clientIpRateLimiter.checkIpRateLimit(clientIp);
            passwordResetService.requestPasswordReset(request);
        } catch (RateLimitException e) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .body(java.util.Map.of("message", e.getMessage()));
        } catch (EmailDeliveryException e) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(java.util.Map.of("message", "Unable to dispatch verification code at this time. Please try again later."));
        } catch (IllegalArgumentException ignored) {
            // Mitigate account enumeration: do not disclose if email is registered
        }
        return ResponseEntity.ok()
                .body(java.util.Map.of("message", "If that email address exists in our system, a password reset code has been dispatched."));
    }

    @PostMapping("/reset-password")
    public ResponseEntity<?> resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
        try {
            passwordResetService.completePasswordReset(request);
            return ResponseEntity.ok().body(java.util.Map.of("message", "Password updated successfully."));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(java.util.Map.of("message", e.getMessage()));
        }
    }
}

