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
        String errorMessage
) {}
