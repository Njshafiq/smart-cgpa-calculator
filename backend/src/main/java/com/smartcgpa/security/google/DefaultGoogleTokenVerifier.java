package com.smartcgpa.security.google;

import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken.Payload;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.smartcgpa.exception.InvalidGoogleTokenException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.Collections;

@Component
public class DefaultGoogleTokenVerifier implements GoogleTokenVerifier {

    private static final Logger log = LoggerFactory.getLogger(DefaultGoogleTokenVerifier.class);

    private final GoogleIdTokenVerifier verifier;
    private final String clientId;

    @Autowired
    public DefaultGoogleTokenVerifier(@Value("${app.auth.google.client-id:}") String clientId) {
        this.clientId = clientId;
        GoogleIdTokenVerifier.Builder builder = new GoogleIdTokenVerifier.Builder(
                new NetHttpTransport(),
                GsonFactory.getDefaultInstance()
        );
        if (clientId != null && !clientId.isBlank()) {
            builder.setAudience(Collections.singletonList(clientId));
        }
        this.verifier = builder.build();
    }

    public DefaultGoogleTokenVerifier(GoogleIdTokenVerifier verifier, String clientId) {
        this.verifier = verifier;
        this.clientId = clientId;
    }

    @Override
    public GoogleUserClaims verify(String idTokenString) {
        if (idTokenString == null || idTokenString.isBlank()) {
            throw new InvalidGoogleTokenException("Google ID token cannot be empty");
        }
        if (clientId == null || clientId.isBlank()) {
            throw new InvalidGoogleTokenException("GOOGLE_CLIENT_ID is not configured on the server");
        }

        GoogleIdToken idToken;
        try {
            idToken = verifier.verify(idTokenString);
        } catch (GeneralSecurityException | IOException e) {
            log.warn("Google ID token verification failed with security or I/O error: {}", e.getMessage());
            throw new InvalidGoogleTokenException("Failed to verify Google ID token: " + e.getMessage(), e);
        } catch (Exception e) {
            log.warn("Malformed Google ID token: {}", e.getMessage());
            throw new InvalidGoogleTokenException("Invalid Google ID token format: " + e.getMessage(), e);
        }

        if (idToken == null) {
            log.warn("Google ID token rejected: signature, issuer, audience or expiration check failed");
            throw new InvalidGoogleTokenException("Google ID token rejected: signature, issuer, audience or expiration check failed");
        }

        return extractAndValidateClaims(idToken.getPayload());
    }

    /**
     * Package-private method to validate mandatory Google claims from verified payload.
     */
    GoogleUserClaims extractAndValidateClaims(Payload payload) {
        if (payload == null) {
            throw new InvalidGoogleTokenException("Google ID token payload is null");
        }

        String sub = payload.getSubject();
        String email = payload.getEmail();
        Boolean emailVerified = payload.getEmailVerified();
        String name = (String) payload.get("name");
        String picture = (String) payload.get("picture");

        if (sub == null || sub.isBlank()) {
            throw new InvalidGoogleTokenException("Google ID token is missing subject ('sub') identifier");
        }
        if (email == null || email.isBlank()) {
            throw new InvalidGoogleTokenException("Google ID token is missing verified email address");
        }
        if (!Boolean.TRUE.equals(emailVerified)) {
            throw new InvalidGoogleTokenException("Google account email is not verified");
        }

        return new GoogleUserClaims(
                sub,
                email,
                true,
                (name != null && !name.isBlank()) ? name : email.split("@")[0],
                picture
        );
    }
}
