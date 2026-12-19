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

    @Override
    public int getGradePoint(String regulationYear, String grade) {
        return getGradePoint(null, regulationYear, grade);
    }

    @Override
    public int getGradePoint(String university, String regulationYear, String grade) {
        if (grade == null) return 0;
        String normalizedGrade = grade.trim().toUpperCase(Locale.ROOT);
        String reg = regulationYear != null ? regulationYear.trim() : "2021";

        boolean isAnnaUniv = (university == null || university.isBlank() || university.toLowerCase(Locale.ROOT).contains("anna"));

        if (isAnnaUniv && "2017".equals(reg)) {
            return switch (normalizedGrade) {
                case "S" -> 10;
                case "A" -> 9;
                case "B" -> 8;
                case "C" -> 7;
                case "D" -> 6;
                case "E" -> 5;
                case "U", "RA", "SA", "W", "AB" -> 0;
                default -> 0;
            };
        } else if (isAnnaUniv) {
            // Anna University Regulation 2021 (Clause 15)
            return switch (normalizedGrade) {
                case "O" -> 10;
                case "A+" -> 9;
                case "A" -> 8;
                case "B+" -> 7;
                case "B" -> 6;
                case "C" -> 5;
                case "RA", "SA", "W", "AB", "U" -> 0;
                default -> 0;
            };
        } else {
            // General / Standard University 10-point scale (UGC / AICTE guidelines)
            return switch (normalizedGrade) {
                case "O", "S", "OUTSTANDING" -> 10;
                case "A+", "EXCELLENT" -> 9;
                case "A", "VERY GOOD" -> 8;
                case "B+", "GOOD" -> 7;
                case "B", "ABOVE AVERAGE" -> 6;
                case "C", "AVERAGE" -> 5;
                case "P", "D", "E", "PASS" -> 4;
                case "F", "RA", "U", "SA", "W", "AB", "FAIL" -> 0;
                default -> 0;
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
        String normalizedGrade = grade.trim().toUpperCase(Locale.ROOT);
        String reg = regulationYear != null ? regulationYear.trim() : "2021";

        boolean isAnnaUniv = (university == null || university.isBlank() || university.toLowerCase(Locale.ROOT).contains("anna"));

        if (isAnnaUniv && "2017".equals(reg)) {
            return switch (normalizedGrade) {
                case "S", "A", "B", "C", "D", "E" -> true;
                default -> false;
            };
        } else if (isAnnaUniv) {
            return switch (normalizedGrade) {
                case "O", "A+", "A", "B+", "B", "C" -> true;
                default -> false;
            };
        } else {
            // General university pass grades
            return switch (normalizedGrade) {
                case "O", "S", "A+", "A", "B+", "B", "C", "P", "D", "E", "PASS", "COMPLETED", "CLEARED" -> true;
                default -> false;
            };
        }
    }

    @Override
    public CalculationResultDto calculateSgpa(String regulationYear, List<SubjectCalculationItem> subjects) {
        return calculateSgpa(null, regulationYear, subjects);
    }

    @Override
    public CalculationResultDto calculateSgpa(String university, String regulationYear, List<SubjectCalculationItem> subjects) {
        if (subjects == null || subjects.isEmpty()) {
            return new CalculationResultDto(
                    BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                    BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                    BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                    BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                    BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                    0,
                    false,
                    List.of()
            );
        }

        BigDecimal totalRegisteredCredits = BigDecimal.ZERO;
        BigDecimal totalEarnedCredits = BigDecimal.ZERO;
        BigDecimal totalWeightedGradePoints = BigDecimal.ZERO;
        int arrearsCount = 0;

        for (SubjectCalculationItem item : subjects) {
            if (item == null || item.isAuditCourse()) {
                continue;
            }

            BigDecimal credits = item.credits() != null ? item.credits() : BigDecimal.ZERO;
            if (credits.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }

            int gradePoint = getGradePoint(university, regulationYear, item.grade());
            boolean isPass = isPassGrade(university, regulationYear, item.grade());

            totalRegisteredCredits = totalRegisteredCredits.add(credits);

            if (isPass) {
                totalEarnedCredits = totalEarnedCredits.add(credits);
            } else {
                arrearsCount++;
            }

            BigDecimal weightedPoints = credits.multiply(BigDecimal.valueOf(gradePoint));
            totalWeightedGradePoints = totalWeightedGradePoints.add(weightedPoints);
        }

        BigDecimal sgpa = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        if (totalRegisteredCredits.compareTo(BigDecimal.ZERO) > 0) {
            sgpa = totalWeightedGradePoints.divide(totalRegisteredCredits, 2, RoundingMode.HALF_UP);
        }

        BigDecimal percentage = calculatePercentage(sgpa);

        return new CalculationResultDto(
                sgpa,
                totalRegisteredCredits.setScale(2, RoundingMode.HALF_UP),
                totalEarnedCredits.setScale(2, RoundingMode.HALF_UP),
                totalWeightedGradePoints.setScale(2, RoundingMode.HALF_UP),
                percentage,
                arrearsCount,
                arrearsCount > 0,
                subjects
        );
    }

    @Override
    public CalculationResultDto calculateCgpa(String regulationYear, List<List<SubjectCalculationItem>> allSemesterSubjects) {
        return calculateCgpa(null, regulationYear, allSemesterSubjects);
    }

    @Override
    public CalculationResultDto calculateCgpa(String university, String regulationYear, List<List<SubjectCalculationItem>> allSemesterSubjects) {
        if (allSemesterSubjects == null || allSemesterSubjects.isEmpty()) {
            return new CalculationResultDto(
                    BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                    BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                    BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                    BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                    BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                    0,
                    false,
                    List.of()
            );
        }

        // CGPA rule (F2, mirrored by frontend backlogTracker.ts): one entry
        // per subject code — the latest attempt. "Latest" ordering is the
        // order of allSemesterSubjects (callers pass semesters in ascending
        // semester order), then item order within a semester; a later
        // occurrence of the same code replaces the earlier one. Pending
        // arrears stay in the denominator at 0 points; retaken credits are
        // never counted twice. Audit / zero-credit rows are ignored and do
        // not erase an earlier credited attempt. Rows without a subject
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
            boolean isPass = isPassGrade(university, regulationYear, item.grade());

            totalRegisteredCredits = totalRegisteredCredits.add(credits);

            if (isPass) {
                totalEarnedCredits = totalEarnedCredits.add(credits);
                int gradePoint = getGradePoint(university, regulationYear, item.grade());
                totalWeightedGradePoints = totalWeightedGradePoints
                        .add(credits.multiply(BigDecimal.valueOf(gradePoint)));
            } else {
                // Pending arrear: credits in denominator, 0 points.
                totalArrears++;
            }
        }

        BigDecimal cgpa = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        if (totalRegisteredCredits.compareTo(BigDecimal.ZERO) > 0) {
            cgpa = totalWeightedGradePoints.divide(totalRegisteredCredits, 2, RoundingMode.HALF_UP);
        }

        BigDecimal percentage = calculatePercentage(cgpa);

        return new CalculationResultDto(
                cgpa,
                totalRegisteredCredits.setScale(2, RoundingMode.HALF_UP),
                totalEarnedCredits.setScale(2, RoundingMode.HALF_UP),
                totalWeightedGradePoints.setScale(2, RoundingMode.HALF_UP),
                percentage,
                totalArrears,
                totalArrears > 0,
                List.of()
        );
    }

    @Override
    public BigDecimal calculatePercentage(BigDecimal cgpa) {
        if (cgpa == null || cgpa.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return cgpa.multiply(BigDecimal.TEN).setScale(2, RoundingMode.HALF_UP);
    }
}
