package com.smartcgpa.dto;

import java.math.BigDecimal;
import java.util.UUID;

public record ExtractedSubjectDto(
        String subjectCode,
        String subjectName,
        BigDecimal credits,
        String grade,
        BigDecimal confidence,
        boolean needsConfirmation,
        String confirmationReason,
        boolean isBacklog,
        String sourceFileName,
        Integer pageNumber
) {
    // Backward-compatible constructor
    public ExtractedSubjectDto(
            String subjectCode,
            String subjectName,
            BigDecimal credits,
            String grade,
            BigDecimal confidence,
            boolean needsConfirmation,
            String confirmationReason,
            boolean isBacklog
    ) {
        this(subjectCode, subjectName, credits, grade, confidence, needsConfirmation, confirmationReason, isBacklog, null, null);
    }
}
