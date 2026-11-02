package com.smartcgpa.dto;

import java.math.BigDecimal;

public record SubjectCalculationItem(
        String subjectCode,
        String subjectName,
        BigDecimal credits,
        String grade,
        boolean isAuditCourse
) {}

