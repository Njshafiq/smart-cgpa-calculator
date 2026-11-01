package com.smartcgpa.security.google;

import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken.Payload;
import com.smartcgpa.exception.InvalidGoogleTokenException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DefaultGoogleTokenVerifierTest {

    private static final String CLIENT_ID = "test-client-id.apps.googleusercontent.com";

    @Test
    @DisplayName("Should extract and validate claims from valid Google ID token payload")
    void shouldExtractAndValidateClaimsSuccessfully() {
        DefaultGoogleTokenVerifier verifier = new DefaultGoogleTokenVerifier(CLIENT_ID);
        Payload payload = new Payload();
        payload.setSubject("google-sub-12345");
        payload.setEmail("student@annauniv.edu");
        payload.setEmailVerified(true);
        payload.set("name", "Arun Kumar");

        GoogleUserClaims claims = verifier.extractAndValidateClaims(payload);

        assertThat(claims).isNotNull();
        assertThat(claims.sub()).isEqualTo("google-sub-12345");
        assertThat(claims.email()).isEqualTo("student@annauniv.edu");
        assertThat(claims.emailVerified()).isTrue();
        assertThat(claims.name()).isEqualTo("Arun Kumar");
    }

    @Test
    @DisplayName("Should reject when raw ID token string is null or blank")
    void shouldRejectWhenTokenIsBlank() {
        DefaultGoogleTokenVerifier verifier = new DefaultGoogleTokenVerifier(CLIENT_ID);

        assertThatThrownBy(() -> verifier.verify(""))
                .isInstanceOf(InvalidGoogleTokenException.class)
                .hasMessageContaining("cannot be empty");

        assertThatThrownBy(() -> verifier.verify(null))
                .isInstanceOf(InvalidGoogleTokenException.class)
                .hasMessageContaining("cannot be empty");
    }

    @Test
    @DisplayName("Should reject when GOOGLE_CLIENT_ID is not configured on server")
    void shouldRejectWhenClientIdNotConfigured() {
        DefaultGoogleTokenVerifier verifier = new DefaultGoogleTokenVerifier("");

        assertThatThrownBy(() -> verifier.verify("sample-raw-token"))
                .isInstanceOf(InvalidGoogleTokenException.class)
                .hasMessageContaining("GOOGLE_CLIENT_ID is not configured");
    }

    @Test
    @DisplayName("Should reject malformed JWT token string")
    void shouldRejectMalformedTokenString() {
        DefaultGoogleTokenVerifier verifier = new DefaultGoogleTokenVerifier(CLIENT_ID);

        assertThatThrownBy(() -> verifier.verify("not-a-valid-jwt-token"))
                .isInstanceOf(InvalidGoogleTokenException.class);
    }

    @Test
    @DisplayName("Should reject tampered or invalid signature token")
    void shouldRejectTamperedToken() {
        DefaultGoogleTokenVerifier verifier = new DefaultGoogleTokenVerifier(CLIENT_ID);

        assertThatThrownBy(() -> verifier.verify("eyJhbGciOiJSUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIxMjMifQ.invalidsignature"))
                .isInstanceOf(InvalidGoogleTokenException.class);
    }

    @Test
    @DisplayName("Should reject when payload is null")
    void shouldRejectWhenPayloadIsNull() {
        DefaultGoogleTokenVerifier verifier = new DefaultGoogleTokenVerifier(CLIENT_ID);

        assertThatThrownBy(() -> verifier.extractAndValidateClaims(null))
                .isInstanceOf(InvalidGoogleTokenException.class)
                .hasMessageContaining("payload is null");
    }

    @Test
    @DisplayName("Should reject when subject ('sub') claim is missing in payload")
    void shouldRejectWhenSubIsMissing() {
        DefaultGoogleTokenVerifier verifier = new DefaultGoogleTokenVerifier(CLIENT_ID);
        Payload payload = new Payload();
        payload.setEmail("student@annauniv.edu");
        payload.setEmailVerified(true);

        assertThatThrownBy(() -> verifier.extractAndValidateClaims(payload))
                .isInstanceOf(InvalidGoogleTokenException.class)
                .hasMessageContaining("missing subject ('sub')");
    }

    @Test
    @DisplayName("Should reject when email claim is missing in payload")
    void shouldRejectWhenEmailIsMissing() {
        DefaultGoogleTokenVerifier verifier = new DefaultGoogleTokenVerifier(CLIENT_ID);
        Payload payload = new Payload();
        payload.setSubject("sub-12345");
        payload.setEmailVerified(true);

        assertThatThrownBy(() -> verifier.extractAndValidateClaims(payload))
                .isInstanceOf(InvalidGoogleTokenException.class)
                .hasMessageContaining("missing verified email address");
    }

    @Test
    @DisplayName("Should reject when Google email_verified claim is false")
    void shouldRejectWhenEmailNotVerified() {
        DefaultGoogleTokenVerifier verifier = new DefaultGoogleTokenVerifier(CLIENT_ID);
        Payload payload = new Payload();
        payload.setSubject("sub-12345");
        payload.setEmail("unverified@gmail.com");
        payload.setEmailVerified(false);

        assertThatThrownBy(() -> verifier.extractAndValidateClaims(payload))
                .isInstanceOf(InvalidGoogleTokenException.class)
                .hasMessageContaining("email is not verified");
    }
}
