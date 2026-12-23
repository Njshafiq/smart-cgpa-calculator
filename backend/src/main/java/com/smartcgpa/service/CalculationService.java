package com.smartcgpa.service;

import com.smartcgpa.dto.CalculationResultDto;
import com.smartcgpa.dto.SubjectCalculationItem;

import java.math.BigDecimal;
import java.util.List;

public interface CalculationService {
    BigDecimal getGradePoint(String regulationYear, String grade);
    BigDecimal getGradePoint(String university, String regulationYear, String grade);

    boolean isPassGrade(String regulationYear, String grade);
    boolean isPassGrade(String university, String regulationYear, String grade);

    CalculationResultDto calculateSgpa(String regulationYear, List<SubjectCalculationItem> subjects);
    CalculationResultDto calculateSgpa(String university, String regulationYear, List<SubjectCalculationItem> subjects);

    CalculationResultDto calculateCgpa(String regulationYear, List<List<SubjectCalculationItem>> allSemesterSubjects);
    CalculationResultDto calculateCgpa(String university, String regulationYear, List<List<SubjectCalculationItem>> allSemesterSubjects);

    BigDecimal calculatePercentage(BigDecimal cgpa);
}
