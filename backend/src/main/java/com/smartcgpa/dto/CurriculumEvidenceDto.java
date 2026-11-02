package com.smartcgpa.dto;

import java.math.BigDecimal;

/**
 * Official curriculum verification evidence connecting extracted subject data
 * directly to official university syllabus PDF documents.
 */
public record CurriculumEvidenceDto(
        String university,
        String regulation,
        String department,
        Integer semester,
        String subjectCode,
        String subjectName,
        BigDecimal credits,
        String category,
        String sourceDocument,
        Integer sourcePage,
        String textExcerpt,
        BoundingBoxDto boundingBox,
        String verificationStatus
) {
    public static final String STATUS_VERIFIED = "VERIFIED_OFFICIAL";
    public static final String STATUS_UNVERIFIED = "UNVERIFIED";
    public static final String STATUS_DISCREPANCY = "DISCREPANCY_FLAGGED";
}

