package com.smartcgpa.security.google;

public record GoogleUserClaims(
        String sub,
        String email,
        boolean emailVerified,
        String name,
        String pictureUrl
) {
}

