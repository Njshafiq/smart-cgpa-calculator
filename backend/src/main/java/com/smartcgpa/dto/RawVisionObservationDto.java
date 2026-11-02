package com.smartcgpa.dto;

import java.util.List;

/**
 * Structured academic document observations returned by a VisionExtractionProvider.
 */
public record RawVisionObservationDto(
        String detectedUniversity,
        String detectedInstitution,
        String detectedDepartment,
        String detectedRegulation,
        Integer detectedSemester,
        String detectedRegisterNumber,
        String detectedStudentName,
        List<VisionSubjectObservationDto> subjects,
        String providerName,
        boolean success,
        String errorMessage,
        String detectedDegree,
        String detectedAcademicYear,
        String detectedExaminationPeriod
) {
    // Backward-compatible 11-arg constructor
    public RawVisionObservationDto(
            String detectedUniversity,
            String detectedInstitution,
            String detectedDepartment,
            String detectedRegulation,
            Integer detectedSemester,
            String detectedRegisterNumber,
            String detectedStudentName,
            List<VisionSubjectObservationDto> subjects,
            String providerName,
            boolean success,
            String errorMessage
    ) {
        this(
                detectedUniversity,
                detectedInstitution,
                detectedDepartment,
                detectedRegulation,
                detectedSemester,
                detectedRegisterNumber,
                detectedStudentName,
                subjects,
                providerName,
                success,
                errorMessage,
                null,
                null,
                null
        );
    }
}
