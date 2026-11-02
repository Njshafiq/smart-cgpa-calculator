package com.smartcgpa.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record ExtractionResultDto(
        UUID uploadId,
        String registerNumber,
        String studentName,
        Integer semesterNumber,
        String regulationYear,
        BigDecimal overallConfidence,
        boolean needsManualReview,
        List<ExtractedSubjectDto> subjects,
        String rawText,
        boolean isAcademicDocument,
        String universityName,
        String institutionName,
        String department,
        String degree,
        String classSection,
        String academicYear,
        String examinationPeriod
) {
    // 10-arg backward-compatible constructor
    public ExtractionResultDto(
            UUID uploadId,
            String registerNumber,
            String studentName,
            Integer semesterNumber,
            String regulationYear,
            BigDecimal overallConfidence,
            boolean needsManualReview,
            List<ExtractedSubjectDto> subjects,
            String rawText,
            boolean isAcademicDocument
    ) {
        this(
                uploadId,
                registerNumber,
                studentName,
                semesterNumber,
                regulationYear,
                overallConfidence,
                needsManualReview,
                subjects,
                rawText,
                isAcademicDocument,
                null,
                null,
                null,
                null,
                null,
                null,
                null
        );
    }

    // 9-arg backward-compatible constructor defaulting isAcademicDocument to true
    public ExtractionResultDto(
            UUID uploadId,
            String registerNumber,
            String studentName,
            Integer semesterNumber,
            String regulationYear,
            BigDecimal overallConfidence,
            boolean needsManualReview,
            List<ExtractedSubjectDto> subjects,
            String rawText
    ) {
        this(uploadId, registerNumber, studentName, semesterNumber, regulationYear, overallConfidence, needsManualReview, subjects, rawText, true);
    }
}
