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
        String examinationPeriod,
        List<String> extractionWarnings,
        boolean timedOut
) {
    public ExtractionResultDto {
        // Never expose null collections: the frontend and the authenticated
        // save path iterate subjects/warnings unconditionally, including on
        // the partial (timed-out) result.
        subjects = subjects == null ? List.of() : List.copyOf(subjects);
        extractionWarnings = extractionWarnings == null ? List.of() : List.copyOf(extractionWarnings);
    }

    // 17-arg backward-compatible constructor (pre round-2 shape)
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
            boolean isAcademicDocument,
            String universityName,
            String institutionName,
            String department,
            String degree,
            String classSection,
            String academicYear,
            String examinationPeriod
    ) {
        this(uploadId, registerNumber, studentName, semesterNumber, regulationYear,
                overallConfidence, needsManualReview, subjects, rawText, isAcademicDocument,
                universityName, institutionName, department, degree, classSection,
                academicYear, examinationPeriod, List.of(), false);
    }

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
