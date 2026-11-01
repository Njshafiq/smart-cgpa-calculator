package com.smartcgpa.dto;

import java.math.BigDecimal;

/**
 * Raw observation extracted by an AI Vision Provider.
 * All fields are unverified observations until validated by the AcademicDataResolver.
 */
public record VisionSubjectObservationDto(
        String rawSubjectCode,
        String rawSubjectName,
        BigDecimal rawCredits,
        String rawGrade,
        String status
) {}
