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
        Integer pageNumber,
        CreditSource creditSource,
        CurriculumEvidenceDto evidence,
        String status,
        BigDecimal internalMarks,
        BigDecimal externalMarks,
        BigDecimal totalMarks,
        Integer originalSemester,
        Boolean isArrear
) {
    // Backward-compatible 16-arg constructor
    public ExtractedSubjectDto(
            String subjectCode,
            String subjectName,
            BigDecimal credits,
            String grade,
            BigDecimal confidence,
            boolean needsConfirmation,
            String confirmationReason,
            boolean isBacklog,
            String sourceFileName,
            Integer pageNumber,
            CreditSource creditSource,
            CurriculumEvidenceDto evidence,
            String status,
            BigDecimal internalMarks,
            BigDecimal externalMarks,
            BigDecimal totalMarks
    ) {
        this(
                subjectCode,
                subjectName,
                credits,
                grade,
                confidence,
                needsConfirmation,
                confirmationReason,
                isBacklog,
                sourceFileName,
                pageNumber,
                creditSource,
                evidence,
                status,
                internalMarks,
                externalMarks,
                totalMarks,
                null,
                false
        );
    }
    // Backward-compatible 12-arg constructor
    public ExtractedSubjectDto(
            String subjectCode,
            String subjectName,
            BigDecimal credits,
            String grade,
            BigDecimal confidence,
            boolean needsConfirmation,
            String confirmationReason,
            boolean isBacklog,
            String sourceFileName,
            Integer pageNumber,
            CreditSource creditSource,
            CurriculumEvidenceDto evidence
    ) {
        this(
                subjectCode,
                subjectName,
                credits,
                grade,
                confidence,
                needsConfirmation,
                confirmationReason,
                isBacklog,
                sourceFileName,
                pageNumber,
                creditSource,
                evidence,
                null,
                null,
                null,
                null
        );
    }

    // Backward-compatible 11-arg constructor
    public ExtractedSubjectDto(
            String subjectCode,
            String subjectName,
            BigDecimal credits,
            String grade,
            BigDecimal confidence,
            boolean needsConfirmation,
            String confirmationReason,
            boolean isBacklog,
            String sourceFileName,
            Integer pageNumber,
            CreditSource creditSource
    ) {
        this(
                subjectCode,
                subjectName,
                credits,
                grade,
                confidence,
                needsConfirmation,
                confirmationReason,
                isBacklog,
                sourceFileName,
                pageNumber,
                creditSource,
                null,
                null,
                null,
                null,
                null
        );
    }

    // Backward-compatible 10-arg constructor
    public ExtractedSubjectDto(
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
        this(
                subjectCode,
                subjectName,
                credits,
                grade,
                confidence,
                needsConfirmation,
                confirmationReason,
                isBacklog,
                sourceFileName,
                pageNumber,
                credits != null ? CreditSource.VERIFIED : CreditSource.UNVERIFIED,
                null,
                null,
                null,
                null,
                null
        );
    }

    // Backward-compatible 8-arg constructor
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
        this(
                subjectCode,
                subjectName,
                credits,
                grade,
                confidence,
                needsConfirmation,
                confirmationReason,
                isBacklog,
                null,
                null,
                credits != null ? CreditSource.VERIFIED : CreditSource.UNVERIFIED,
                null,
                null,
                null,
                null,
                null
        );
    }
}
