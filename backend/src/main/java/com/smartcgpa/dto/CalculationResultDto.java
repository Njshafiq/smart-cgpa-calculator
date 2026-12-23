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
                gpa == null
                        ? "GPA is not applicable: no passed subjects yet."
                        : null
        );
    }
}
