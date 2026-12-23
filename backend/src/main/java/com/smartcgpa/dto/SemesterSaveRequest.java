package com.smartcgpa.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.util.List;

public record SemesterSaveRequest(
        @NotNull(message = "Semester number is required")
        @Min(value = 1, message = "Semester number must be at least 1")
        @Max(value = 10, message = "Semester number cannot exceed 10")
        Integer semesterNumber,

        @NotBlank(message = "Regulation year is required")
        @Pattern(regexp = "^(2017|2021|[0-9]{4})$", message = "Regulation year must be a valid 4-digit regulation (e.g. 2017, 2021, 2025)")
        String regulationYear,

        @DecimalMin(value = "0.0", message = "SGPA cannot be negative")
        @DecimalMax(value = "10.0", message = "SGPA cannot exceed 10.0")
        BigDecimal sgpa,

        @Min(value = 0, message = "Total credits registered cannot be negative")
        int totalCreditsRegistered,

        @Min(value = 0, message = "Total credits earned cannot be negative")
        int totalCreditsEarned,

        boolean forceOverwrite,

        @NotNull(message = "Subjects list is required")
        @NotEmpty(message = "Subjects list cannot be empty")
        @Valid
        List<@Valid SubjectSaveDto> subjects
) {}
