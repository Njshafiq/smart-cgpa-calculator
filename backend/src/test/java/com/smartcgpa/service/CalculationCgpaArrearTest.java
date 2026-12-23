package com.smartcgpa.service;

import com.smartcgpa.dto.CalculationResultDto;
import com.smartcgpa.dto.SubjectCalculationItem;
import com.smartcgpa.service.impl.CalculationServiceImpl;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * One CGPA rule across backend and frontend (backlogTracker.ts) —
 * latest attempt per subject code, only passed/cleared attempts in
 * numerator and denominator, retaken credits never counted twice.
 * Semesters are passed in ascending semester order.
 */
class CalculationCgpaArrearTest {

    private final CalculationService calculationService = new CalculationServiceImpl();

    private static SubjectCalculationItem subject(String code, String credits, String grade) {
        return new SubjectCalculationItem(code, code + " name", new BigDecimal(credits), grade, false);
    }

    @Test
    void clearedArrearCountsCreditsOnceAtLatestGrade() {
        // CS3352 RA in Sem 3 (3 cr), cleared B+ (7 pts) in Sem 5, plus CS3351 A (8 pts, 3 cr).
        // Latest-per-code: (3*7 + 3*8) / 6 = 45/6 = 7.50. Old all-attempts rule gave 45/9 = 5.00.
        CalculationResultDto result = calculationService.calculateCgpa("2021", List.of(
                List.of(subject("CS3351", "3", "A"), subject("CS3352", "3", "RA")),
                List.of(subject("CS3352", "3", "B+"))
        ));

        assertEquals(new BigDecimal("7.50"), result.gpa());
        assertEquals(new BigDecimal("6.00"), result.totalCreditsRegistered());
        assertEquals(new BigDecimal("6.00"), result.totalCreditsEarned());
        assertEquals(0, result.arrearsCount());
    }

    @Test
    void pendingArrearExcludedFromNumeratorAndDenominator() {
        // CS3351 A (3 cr, 8 pts) + CS3352 RA pending (3 cr): passed-only 24/3 = 8.00.
        CalculationResultDto result = calculationService.calculateCgpa("2021", List.of(
                List.of(subject("CS3351", "3", "A"), subject("CS3352", "3", "RA"))
        ));

        assertEquals(new BigDecimal("8.00"), result.gpa());
        assertEquals(new BigDecimal("6.00"), result.totalCreditsRegistered());
        assertEquals(new BigDecimal("3.00"), result.totalCreditsEarned());
        assertEquals(1, result.arrearsCount());
    }

    @Test
    void twoDifferentCodesBothCounted() {
        // CS3351 A (3 cr, 8 pts) + CS3352 B+ (3 cr, 7 pts): 45/6 = 7.50.
        CalculationResultDto result = calculationService.calculateCgpa("2021", List.of(
                List.of(subject("CS3351", "3", "A")),
                List.of(subject("CS3352", "3", "B+"))
        ));

        assertEquals(new BigDecimal("7.50"), result.gpa());
        assertEquals(new BigDecimal("6.00"), result.totalCreditsRegistered());
        assertEquals(new BigDecimal("6.00"), result.totalCreditsEarned());
    }

    @Test
    void latestAttemptWinsEvenWhenItFailsAgain() {
        // Pass then later fail (improvement attempt / data error): latest RA
        // is pending again, so no passed subjects remain and CGPA is null.
        CalculationResultDto result = calculationService.calculateCgpa("2021", List.of(
                List.of(subject("CS3352", "3", "B+")),
                List.of(subject("CS3352", "3", "RA"))
        ));

        org.junit.jupiter.api.Assertions.assertNull(result.gpa());
        assertEquals(new BigDecimal("3.00"), result.totalCreditsRegistered());
        assertEquals(new BigDecimal("0.00"), result.totalCreditsEarned());
        assertEquals(1, result.arrearsCount());
    }
}
