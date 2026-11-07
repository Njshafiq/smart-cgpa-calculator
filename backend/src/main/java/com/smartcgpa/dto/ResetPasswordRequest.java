package com.smartcgpa.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ResetPasswordRequest(
        @NotBlank String token,
        @NotBlank @Size(min = 6) String newPassword,
        String email
) {
    public ResetPasswordRequest(String token, String newPassword) {
        this(token, newPassword, null);
    }
}

