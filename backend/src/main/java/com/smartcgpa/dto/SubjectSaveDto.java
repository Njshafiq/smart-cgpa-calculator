package com.smartcgpa.dto;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;

public record SubjectSaveDto(
        @NotBlank(message = "Subject code is required")
        @Size(max = 20, message = "Subject code cannot exceed 20 characters")
        String subjectCode,

        @NotBlank(message = "Subject name is required")
        @Size(max = 255, message = "Subject name cannot exceed 255 characters")
        String subjectName,

        @NotNull(message = "Credits are required")
        @DecimalMin(value = "0.0", message = "Credits cannot be negative")
        @DecimalMax(value = "10.0", message = "Credits cannot exceed 10.0")
        BigDecimal credits,

        @NotBlank(message = "Grade is required")
        @Pattern(regexp = "^(O|A\\+|A|B\\+|B|C|U|RA|SA|W|AB)$", message = "Invalid grade. Must be a recognized Anna University grade (e.g. O, A+, A, B+, B, C, U, RA, SA, W, AB)")
        String grade,

        @Min(value = 1, message = "Attempt number must be at least 1")
        Integer attemptNumber,

        Boolean isBacklog,

        Boolean isCleared
) {}
