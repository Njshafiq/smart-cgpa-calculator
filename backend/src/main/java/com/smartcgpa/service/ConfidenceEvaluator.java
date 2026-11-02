package com.smartcgpa.service;

import com.smartcgpa.dto.ExtractedSubjectDto;
import java.math.BigDecimal;
import java.util.List;

public interface ConfidenceEvaluator {
    record EvaluationResult(BigDecimal score, boolean needsConfirmation, String reason) {}

    EvaluationResult evaluateSubject(String subjectCode, String grade, BigDecimal credits, String regulation);
    BigDecimal computeOverallConfidence(List<ExtractedSubjectDto> subjects);
}

