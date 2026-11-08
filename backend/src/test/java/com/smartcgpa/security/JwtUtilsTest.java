package com.smartcgpa.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class JwtUtilsTest {

    private static final String VALID_SECRET = "01234567890123456789012345678901"; // 32 characters = 256 bits
    private static final long EXPIRATION_MS = 3600000;

    @Test
    @DisplayName("Should throw IllegalStateException when secret is null")
    void shouldThrowWhenSecretIsNull() {
        IllegalStateException ex = assertThrows(IllegalStateException.class, () ->
                new JwtUtils(null, EXPIRATION_MS));
        assertTrue(ex.getMessage().contains("APP_JWT_SECRET is missing or empty"));
    }

    @Test
    @DisplayName("Should throw IllegalStateException when secret is empty or whitespace")
    void shouldThrowWhenSecretIsEmpty() {
        IllegalStateException ex1 = assertThrows(IllegalStateException.class, () ->
                new JwtUtils("", EXPIRATION_MS));
        assertTrue(ex1.getMessage().contains("APP_JWT_SECRET is missing or empty"));

        IllegalStateException ex2 = assertThrows(IllegalStateException.class, () ->
                new JwtUtils("   ", EXPIRATION_MS));
        assertTrue(ex2.getMessage().contains("APP_JWT_SECRET is missing or empty"));
    }

    @Test
    @DisplayName("Should throw IllegalStateException when secret is under 256 bits (32 bytes)")
    void shouldThrowWhenSecretIsWeak() {
        String weakSecret = "short-secret-only-24-bytes"; // 26 bytes < 32 bytes
        IllegalStateException ex = assertThrows(IllegalStateException.class, () ->
                new JwtUtils(weakSecret, EXPIRATION_MS));
        assertTrue(ex.getMessage().contains("insufficient entropy"));
        assertFalse(ex.getMessage().contains(weakSecret), "Exception message must never log or leak secret value");
    }

    @Test
    @DisplayName("Should successfully initialize, sign, and validate token with strong secret")
    void shouldInitializeAndSignWithValidSecret() {
        JwtUtils jwtUtils = new JwtUtils(VALID_SECRET, EXPIRATION_MS);

        UUID userId = UUID.randomUUID();
        String email = "student@annauniv.edu";

        String token = jwtUtils.generateToken(userId, email);
        assertNotNull(token);
        assertTrue(jwtUtils.validateToken(token));
        assertEquals(userId, jwtUtils.getUserIdFromToken(token));
    }

    @Test
    @DisplayName("Should reject invalid or tampered token")
    void shouldRejectInvalidToken() {
        JwtUtils jwtUtils = new JwtUtils(VALID_SECRET, EXPIRATION_MS);
        assertFalse(jwtUtils.validateToken("invalid.token.structure"));
        assertFalse(jwtUtils.validateToken(null));
        assertFalse(jwtUtils.validateToken(""));
    }
}

