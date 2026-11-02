package com.smartcgpa.dto;

import java.math.BigDecimal;
import java.util.List;

public record SemesterSaveRequest(
        int semesterNumber,
        String regulationYear,
        BigDecimal sgpa,
        int totalCreditsRegistered,
        int totalCreditsEarned,
        boolean forceOverwrite,
        List<SubjectSaveDto> subjects
) {}

