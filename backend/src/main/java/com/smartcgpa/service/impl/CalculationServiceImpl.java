package com.smartcgpa.service.impl;

import com.smartcgpa.dto.CalculationResultDto;
import com.smartcgpa.dto.SubjectCalculationItem;
import com.smartcgpa.service.CalculationService;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Locale;

@Service
public class CalculationServiceImpl implements CalculationService {

    private static BigDecimal gp(String v) { return new BigDecimal(v); }

    @Override
    public BigDecimal getGradePoint(String regulationYear, String grade) {
        return getGradePoint(null, regulationYear, grade);
    }

    @Override
    public BigDecimal getGradePoint(String university, String regulationYear, String grade) {
        if (grade == null) return BigDecimal.ZERO;
        String g = grade.trim().toUpperCase(Locale.ROOT);
        String reg = regulationYear != null ? regulationYear.trim() : "2021";
        boolean isAnnaUniv = (university == null || university.isBlank()
                || university.toLowerCase(Locale.ROOT).contains("anna"));

        if (isAnnaUniv && "2025".equals(reg)) {
            // Anna University Academic Regulations 2025
            return switch (g) {
                case "S" -> gp("10");
                case "A+" -> gp("9");
                case "A" -> gp("8");
                case "B+" -> gp("7");
                case "B" -> gp("6.5");
                case "C+" -> gp("6");
                case "C" -> gp("5");
                case "U", "SA", "WC", "AB" -> BigDecimal.ZERO;
                default -> BigDecimal.ZERO;
            };
        } else if (isAnnaUniv && "2017".equals(reg)) {
            // Anna University Regulations 2017 (no C grade; S/A/B/C/D/E is R2013)
            return switch (g) {
                case "O" -> gp("10");
                case "A+" -> gp("9");
                case "A" -> gp("8");
                case "B+" -> gp("7");
                case "B" -> gp("6");
                case "RA", "SA", "W", "AB" -> BigDecimal.ZERO;
                default -> BigDecimal.ZERO;
            };
        } else if (isAnnaUniv) {
            // Anna University Regulation 2021 (Clause 15)
            return switch (g) {
                case "O" -> gp("10");
                case "A+" -> gp("9");
                case "A" -> gp("8");
                case "B+" -> gp("7");
                case "B" -> gp("6");
                case "C" -> gp("5");
                case "RA", "SA", "W", "AB", "U", "WD" -> BigDecimal.ZERO;
                default -> BigDecimal.ZERO;
            };
        } else {
            // General / Standard University 10-point scale (UGC / AICTE guidelines)
            return switch (g) {
                case "O", "S", "OUTSTANDING" -> gp("10");
                case "A+", "EXCELLENT" -> gp("9");
                case "A", "VERY GOOD" -> gp("8");
                case "B+", "GOOD" -> gp("7");
                case "B", "ABOVE AVERAGE" -> gp("6");
                case "C+", "C", "AVERAGE" -> gp("5");
                case "P", "D", "E", "PASS" -> gp("4");
                case "F", "RA", "U", "SA", "W", "WD", "WC", "AB", "FAIL" -> BigDecimal.ZERO;
                default -> BigDecimal.ZERO;
            };
        }
    }

    @Override
    public boolean isPassGrade(String regulationYear, String grade) {
        return isPassGrade(null, regulationYear, grade);
    }

    @Override
    public boolean isPassGrade(String university, String regulationYear, String grade) {
        if (grade == null) return false;
        String g = grade.trim().toUpperCase(Locale.ROOT);
        String reg = regulationYear != null ? regulationYear.trim() : "2021";
        boolean isAnnaUniv = (university == null || university.isBlank()
                || university.toLowerCase(Locale.ROOT).contains("anna"));

        if (isAnnaUniv && "2025".equals(reg)) {
            return switch (g) {
                case "S", "A+", "A", "B+", "B", "C+", "C" -> true;
                default -> false;
            };
        } else if (isAnnaUniv && "2017".equals(reg)) {
            return switch (g) {
                case "O", "A+", "A", "B+", "B" -> true;
                default -> false;
            };
        } else if (isAnnaUniv) {
            return switch (g) {
                case "O", "A+", "A", "B+", "B", "C" -> true;
                default -> false;
            };
        } else {
            return switch (g) {
                case "O", "S", "A+", "A", "B+", "B", "C+", "C", "P", "D", "E",
                     "PASS", "COMPLETED", "CLEARED" -> true;
                default -> false;
            };
        }
    }

    private static CalculationResultDto emptyResult(List<SubjectCalculationItem> subjects) {
        BigDecimal zero = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        return new CalculationResultDto(null, zero, zero, zero, null, 0, false,
                subjects != null ? subjects : List.of(),
                "GPA is not applicable: no passed subjects yet.");
    }

    @Override
    public CalculationResultDto calculateSgpa(String regulationYear, List<SubjectCalculationItem> subjects) {
        return calculateSgpa(null, regulationYear, subjects);
    }

    @Override
    public CalculationResultDto calculateSgpa(String university, String regulationYear, List<SubjectCalculationItem> subjects) {
        if (subjects == null || subjects.isEmpty()) {
            return emptyResult(List.of());
        }

        // Official Anna University rule: GPA is over passed/cleared courses
        // only. Failed (RA/U), absent (SA/AB) and withdrawn (W/WD/WC)
        // subjects are excluded from numerator AND denominator; they stay
        // in the record as arrears until cleared.
        BigDecimal totalRegisteredCredits = BigDecimal.ZERO;
        BigDecimal totalEarnedCredits = BigDecimal.ZERO;
        BigDecimal totalWeightedGradePoints = BigDecimal.ZERO;
        int arrearsCount = 0;

        for (SubjectCalculationItem item : subjects) {
            if (item == null || item.isAuditCourse()) continue;
            BigDecimal credits = item.credits() != null ? item.credits() : BigDecimal.ZERO;
            if (credits.compareTo(BigDecimal.ZERO) <= 0) continue;

            totalRegisteredCredits = totalRegisteredCredits.add(credits);
            if (isPassGrade(university, regulationYear, item.grade())) {
                totalEarnedCredits = totalEarnedCredits.add(credits);
                totalWeightedGradePoints = totalWeightedGradePoints
                        .add(credits.multiply(getGradePoint(university, regulationYear, item.grade())));
            } else {
                arrearsCount++;
            }
        }

        BigDecimal sgpa = totalEarnedCredits.compareTo(BigDecimal.ZERO) > 0
                ? totalWeightedGradePoints.divide(totalEarnedCredits, 2, RoundingMode.HALF_UP)
                : null;

        return new CalculationResultDto(
                sgpa,
                totalRegisteredCredits.setScale(2, RoundingMode.HALF_UP),
                totalEarnedCredits.setScale(2, RoundingMode.HALF_UP),
                totalWeightedGradePoints.setScale(2, RoundingMode.HALF_UP),
                calculatePercentage(sgpa),
                arrearsCount,
                arrearsCount > 0,
                subjects,
                sgpa == null ? "GPA is not applicable: no passed subjects yet." : null
        );
    }

    @Override
    public CalculationResultDto calculateCgpa(String regulationYear, List<List<SubjectCalculationItem>> allSemesterSubjects) {
        return calculateCgpa(null, regulationYear, allSemesterSubjects);
    }

    @Override
    public CalculationResultDto calculateCgpa(String university, String regulationYear, List<List<SubjectCalculationItem>> allSemesterSubjects) {
        if (allSemesterSubjects == null || allSemesterSubjects.isEmpty()) {
            return emptyResult(List.of());
        }

        // CGPA rule (mirrored by frontend backlogTracker.ts): one entry per
        // subject code — the latest attempt. "Latest" ordering is the order
        // of allSemesterSubjects (callers pass semesters in ascending
        // semester order), then item order within a semester; a later
        // occurrence of the same code replaces the earlier one. Only
        // passed/cleared latest attempts enter numerator and denominator;
        // pending arrears are excluded until cleared and retaken credits
        // are never counted twice. Audit / zero-credit rows are ignored and
        // do not erase an earlier credited attempt. Rows without a subject
        // code cannot be matched across attempts, so each counts once.
        java.util.Map<String, SubjectCalculationItem> latestByCode = new java.util.LinkedHashMap<>();
        int codelessCount = 0;
        for (List<SubjectCalculationItem> semester : allSemesterSubjects) {
            if (semester == null) continue;
            for (SubjectCalculationItem item : semester) {
                if (item == null || item.isAuditCourse()) continue;
                BigDecimal credits = item.credits() != null ? item.credits() : BigDecimal.ZERO;
                if (credits.compareTo(BigDecimal.ZERO) <= 0) continue;
                String code = item.subjectCode() != null ? item.subjectCode().trim().toUpperCase(Locale.ROOT) : "";
                String key = code.isEmpty() ? "\0codeless-" + (codelessCount++) : code;
                latestByCode.put(key, item);
            }
        }

        BigDecimal totalRegisteredCredits = BigDecimal.ZERO;
        BigDecimal totalEarnedCredits = BigDecimal.ZERO;
        BigDecimal totalWeightedGradePoints = BigDecimal.ZERO;
        int totalArrears = 0;

        for (SubjectCalculationItem item : latestByCode.values()) {
            BigDecimal credits = item.credits();
            totalRegisteredCredits = totalRegisteredCredits.add(credits);
            if (isPassGrade(university, regulationYear, item.grade())) {
                totalEarnedCredits = totalEarnedCredits.add(credits);
                totalWeightedGradePoints = totalWeightedGradePoints
                        .add(credits.multiply(getGradePoint(university, regulationYear, item.grade())));
            } else {
                totalArrears++;
            }
        }

        BigDecimal cgpa = totalEarnedCredits.compareTo(BigDecimal.ZERO) > 0
                ? totalWeightedGradePoints.divide(totalEarnedCredits, 2, RoundingMode.HALF_UP)
                : null;

        return new CalculationResultDto(
                cgpa,
                totalRegisteredCredits.setScale(2, RoundingMode.HALF_UP),
                totalEarnedCredits.setScale(2, RoundingMode.HALF_UP),
                totalWeightedGradePoints.setScale(2, RoundingMode.HALF_UP),
                calculatePercentage(cgpa),
                totalArrears,
                totalArrears > 0,
                List.of(),
                cgpa == null ? "CGPA is not applicable: no passed subjects yet." : null
        );
    }

    @Override
    public BigDecimal calculatePercentage(BigDecimal cgpa) {
        if (cgpa == null) return null;
        return cgpa.multiply(BigDecimal.TEN).setScale(2, RoundingMode.HALF_UP);
    }
}
