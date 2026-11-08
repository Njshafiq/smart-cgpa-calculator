package com.smartcgpa.dto;

import java.math.BigDecimal;

public record SubjectSearchResultDto(
        String subjectCode,
        String subjectName,
        BigDecimal credits,
        String category,
        Integer semester,
        String department,
        boolean isVerified
) {}

