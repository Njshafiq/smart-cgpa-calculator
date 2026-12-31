package com.smartcgpa.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.UUID;

@Component
public class JwtUtils {

    /** Claim carrying the user's session-token version at issue time. */
    public static final String TOKEN_VERSION_CLAIM = "tv";

    private final SecretKey key;
    private final long expirationMs;

    public JwtUtils(
            @Value("${app.jwt.secret:}") String secret,
            @Value("${app.jwt.expiration-ms:86400000}") long expirationMs) {
        if (secret == null || secret.trim().isEmpty()) {
            throw new IllegalStateException("JWT secret configuration error: APP_JWT_SECRET is missing or empty. A cryptographically secure secret of at least 256 bits (32 bytes) must be configured in the deployment environment (e.g. Render -> service -> Environment -> APP_JWT_SECRET).");
        }
        byte[] secretBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (secretBytes.length < 32) {
            throw new IllegalStateException("JWT secret configuration error: APP_JWT_SECRET has insufficient entropy (" + (secretBytes.length * 8) + " bits). Minimum 256 bits (32 bytes) required.");
        }
        this.key = Keys.hmacShaKeyFor(secretBytes);
        this.expirationMs = expirationMs;
    }

    /**
     * Issues a token stamped with the user's current token version. A
     * password reset bumps the stored version, which invalidates every
     * token issued before it (checked in {@link JwtAuthFilter}).
     * Expiry stays 24h by default: short enough to bound a stolen token,
     * long enough that students are not asked to sign in again mid-day.
     */
    public String generateToken(UUID userId, String email, int tokenVersion) {
        Date now = new Date();
        Date expiryDate = new Date(now.getTime() + expirationMs);

        return Jwts.builder()
                .subject(userId.toString())
                .claim("email", email)
                .claim(TOKEN_VERSION_CLAIM, tokenVersion)
                .issuedAt(now)
                .expiration(expiryDate)
                .signWith(key)
                .compact();
    }

    /** Version-0 token; kept for callers/tests that predate token versioning. */
    public String generateToken(UUID userId, String email) {
        return generateToken(userId, email, 0);
    }

    public UUID getUserIdFromToken(String token) {
        return UUID.fromString(parseClaims(token).getSubject());
    }

    /**
     * Token version stamped in the token. Legacy tokens issued before
     * token versioning have no "tv" claim and count as version 0, which
     * matches the database default -- existing sessions survive the
     * upgrade and are only invalidated by an actual password reset.
     */
    public int getTokenVersionFromToken(String token) {
        Object claim = parseClaims(token).get(TOKEN_VERSION_CLAIM);
        return claim instanceof Number number ? number.intValue() : 0;
    }

    public boolean validateToken(String token) {
        try {
            parseClaims(token);
            return true;
        } catch (JwtException | IllegalArgumentException e) {
            return false;
        }
    }

    private Claims parseClaims(String token) {
        return Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }
}
