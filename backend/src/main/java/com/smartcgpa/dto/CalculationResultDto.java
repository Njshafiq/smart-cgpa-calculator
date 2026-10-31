package com.smartcgpa.dto;

import java.math.BigDecimal;
import java.util.List;

public record CalculationResultDto(
        BigDecimal gpa,
        BigDecimal totalCreditsRegistered,
        BigDecimal totalCreditsEarned,
        BigDecimal totalGradePoints,
        BigDecimal percentageEquivalent,
        int arrearsCount,
        boolean hasArrears,
        List<SubjectCalculationItem> subjects,
        String message
) {
    // Backward-compatible constructor without message
    public CalculationResultDto(
            BigDecimal gpa,
            BigDecimal totalCreditsRegistered,
            BigDecimal totalCreditsEarned,
            BigDecimal totalGradePoints,
            BigDecimal percentageEquivalent,
            int arrearsCount,
            boolean hasArrears,
            List<SubjectCalculationItem> subjects
    ) {
        this(
                gpa,
                totalCreditsRegistered,
                totalCreditsEarned,
                totalGradePoints,
                percentageEquivalent,
                arrearsCount,
                hasArrears,
                subjects,
                totalCreditsRegistered != null && totalCreditsRegistered.compareTo(BigDecimal.ZERO) == 0
                        ? "Semester contains only non-credit / audit courses. GPA is not applicable (0.00)."
                        : null
        );
    }
}
