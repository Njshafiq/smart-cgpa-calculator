package com.smartcgpa.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank @Email String email,
        @NotBlank @Size(min = 6) String password,
        @NotBlank String fullName,
        String university,
        String college,
        String department,
        String regulation,
        Integer admissionYear,
        String registerNumber
) {
}

