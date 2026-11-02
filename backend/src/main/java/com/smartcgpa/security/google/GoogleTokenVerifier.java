package com.smartcgpa.security.google;

public interface GoogleTokenVerifier {
    /**
     * Verifies the cryptographic signature, issuer, audience, and expiration
     * of a Google ID token and returns verified identity claims.
     *
     * @param idTokenString the raw Google ID token (JWT)
     * @return verified Google identity claims
     * @throws com.smartcgpa.exception.InvalidGoogleTokenException if verification fails
     */
    GoogleUserClaims verify(String idTokenString);
}

