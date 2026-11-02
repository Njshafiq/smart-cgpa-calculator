package com.smartcgpa.dto;

import java.math.BigDecimal;
import java.util.UUID;

public record SemesterResponseDto(
        UUID id,
        Integer semesterNumber,
        String regulationYear,
        BigDecimal sgpa,
        BigDecimal cgpa,
        Integer totalCreditsRegistered,
        Integer totalCreditsEarned
) {
}

