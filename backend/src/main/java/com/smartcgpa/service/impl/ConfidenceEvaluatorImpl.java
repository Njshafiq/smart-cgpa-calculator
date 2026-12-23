package com.smartcgpa.service.impl;

import com.smartcgpa.dto.ExtractedSubjectDto;
import com.smartcgpa.service.CalculationService;
import com.smartcgpa.service.ConfidenceEvaluator;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.regex.Pattern;

/**
 * University-agnostic confidence evaluator.
 * Evaluates subject code formats, grades, and credits across universities without
 * penalizing non-Anna University code conventions.
 */
@Service
public class ConfidenceEvaluatorImpl implements ConfidenceEvaluator {

    private final CalculationService calculationService;
    // Standard academic subject code pattern across universities (e.g. CS3351, 18CS51, MATH101, EC-301)
    private static final Pattern ACADEMIC_CODE_PATTERN = Pattern.compile("^[A-Za-z0-9]{1,5}[-_]?[A-Za-z0-9]{1,5}$");

    public ConfidenceEvaluatorImpl(CalculationService calculationService) {
        this.calculationService = calculationService;
    }

    @Override
    public EvaluationResult evaluateSubject(String subjectCode, String grade, BigDecimal credits, String regulation) {
        BigDecimal score = BigDecimal.valueOf(1.00);
        StringBuilder reason = new StringBuilder();

        // 1. Check Subject Code Format (University-agnostic)
        if (subjectCode == null || subjectCode.isBlank() || !ACADEMIC_CODE_PATTERN.matcher(subjectCode.trim().toUpperCase()).matches()) {
            score = score.subtract(BigDecimal.valueOf(0.30));
            reason.append("Subject code requires verification. ");
        }

        // 2. Check Grade validity
        BigDecimal gp = calculationService.getGradePoint(regulation, grade);
        boolean isPass = calculationService.isPassGrade(regulation, grade);
        if (grade == null || (gp.compareTo(BigDecimal.ZERO) == 0 && !isPass && !isExplicitFailGrade(grade))) {
            score = score.subtract(BigDecimal.valueOf(0.40));
            reason.append("Grade '").append(grade).append("' is unrecognized. ");
        }

        // 3. Check Credits. Verified zero-credit subjects are legitimate (F13);
        // missing, negative, or implausibly large credits are not.
        boolean creditsInvalid = credits == null
                || credits.compareTo(BigDecimal.ZERO) < 0
                || credits.compareTo(BigDecimal.TEN) > 0;
        if (creditsInvalid) {
            score = score.subtract(BigDecimal.valueOf(0.40));
            reason.append(credits == null
                    ? "Missing or unverified credit value. "
                    : "Credit value out of plausible range. ");
        }

        if (score.compareTo(BigDecimal.ZERO) < 0) {
            score = BigDecimal.ZERO;
        }

        score = score.setScale(2, RoundingMode.HALF_UP);
        boolean needsConfirmation = score.compareTo(BigDecimal.valueOf(0.85)) < 0 || creditsInvalid;

        return new EvaluationResult(score, needsConfirmation, reason.toString().trim());
    }

    private boolean isExplicitFailGrade(String grade) {
        if (grade == null) return false;
        String g = grade.trim().toUpperCase();
        return g.equals("RA") || g.equals("U") || g.equals("SA") || g.equals("W") || g.equals("WD") || g.equals("WC") || g.equals("AB")
                || g.equals("F") || g.equals("FAIL") || g.equals("ABSENT");
    }

    @Override
    public BigDecimal computeOverallConfidence(List<ExtractedSubjectDto> subjects) {
        if (subjects == null || subjects.isEmpty()) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        BigDecimal sum = BigDecimal.ZERO;
        for (ExtractedSubjectDto s : subjects) {
            sum = sum.add(s.confidence() != null ? s.confidence() : BigDecimal.ZERO);
        }
        return sum.divide(BigDecimal.valueOf(subjects.size()), 2, RoundingMode.HALF_UP);
    }
}
