package com.smartcgpa.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record SemesterResponseDto(
        UUID id,
        Integer semesterNumber,
        String regulationYear,
        BigDecimal sgpa,
        BigDecimal cgpa,
        Integer totalCreditsRegistered,
        Integer totalCreditsEarned,
        List<SubjectSaveDto> subjects
) {
    public SemesterResponseDto(
            UUID id,
            Integer semesterNumber,
            String regulationYear,
            BigDecimal sgpa,
            BigDecimal cgpa,
            Integer totalCreditsRegistered,
            Integer totalCreditsEarned
    ) {
        this(id, semesterNumber, regulationYear, sgpa, cgpa, totalCreditsRegistered, totalCreditsEarned, List.of());
    }
}
