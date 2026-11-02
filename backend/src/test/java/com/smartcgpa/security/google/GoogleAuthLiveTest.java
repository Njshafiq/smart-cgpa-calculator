package com.smartcgpa.security.google;

import com.smartcgpa.exception.InvalidGoogleTokenException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * LIVE GOOGLE AUTHENTICATION TEST.
 * 
 * Distinguishes mocked unit tests from real end-to-end Google Identity Services verification.
 * 
 * When GOOGLE_ID_TOKEN and GOOGLE_CLIENT_ID environment variables are present,
 * this test performs full live cryptographic signature and certificate verification
 * against Google's public JWKS endpoints.
 * 
 * When not present in the CI / local environment, it safely skips live network calls.
 */
class GoogleAuthLiveTest {

    private static final Logger log = LoggerFactory.getLogger(GoogleAuthLiveTest.class);

    @Test
    @DisplayName("LIVE GOOGLE AUTH: Validates against live Google Identity Services if GOOGLE_ID_TOKEN is configured")
    void testLiveGoogleTokenVerificationIfConfigured() {
        String liveIdToken = System.getenv("GOOGLE_ID_TOKEN");
        String liveClientId = System.getenv("GOOGLE_CLIENT_ID");

        if (liveIdToken == null || liveIdToken.isBlank() || liveClientId == null || liveClientId.isBlank()) {
            log.info("[LIVE GOOGLE AUTH TEST SKIPPED] GOOGLE_ID_TOKEN or GOOGLE_CLIENT_ID not set in environment.");
            log.info("To execute live verification against Google servers: set GOOGLE_ID_TOKEN and GOOGLE_CLIENT_ID.");
            return;
        }

        log.info("[LIVE GOOGLE AUTH TEST EXECUTING] Verifying live Google ID Token against Google JWKS...");
        DefaultGoogleTokenVerifier verifier = new DefaultGoogleTokenVerifier(liveClientId);
        GoogleUserClaims claims = verifier.verify(liveIdToken);

        assertThat(claims).isNotNull();
        assertThat(claims.sub()).isNotEmpty();
        assertThat(claims.email()).isNotEmpty();
        assertThat(claims.emailVerified()).isTrue();
        log.info("[LIVE GOOGLE AUTH SUCCESS] Verified live Google account: email={}, sub={}", claims.email(), claims.sub());
    }

    @Test
    @DisplayName("LIVE GOOGLE AUTH: Ensures tampered token is rejected by live Google verifier")
    void testLiveGoogleVerifierRejectsTamperedToken() {
        DefaultGoogleTokenVerifier verifier = new DefaultGoogleTokenVerifier("1234567890-test.apps.googleusercontent.com");
        
        assertThatThrownBy(() -> verifier.verify("eyJhbGciOiJSUzI1NiIsInR5cCI6IkpXVCJ9.invalid.signature"))
                .isInstanceOf(InvalidGoogleTokenException.class);
    }
}

