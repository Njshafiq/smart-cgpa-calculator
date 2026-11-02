package com.smartcgpa.dto;

import java.math.BigDecimal;
import java.util.List;

public record SubjectSaveDto(
        String subjectCode,
        String subjectName,
        BigDecimal credits,
        String grade,
        Integer attemptNumber,
        Boolean isBacklog,
        Boolean isCleared
) {}

