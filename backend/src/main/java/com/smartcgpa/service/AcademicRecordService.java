package com.smartcgpa.service;

import com.smartcgpa.dto.SemesterResponseDto;
import com.smartcgpa.dto.SemesterSaveRequest;

import java.util.List;
import java.util.UUID;

public interface AcademicRecordService {
    SemesterResponseDto saveSemester(UUID userId, SemesterSaveRequest request);
    List<SemesterResponseDto> getSemesters(UUID userId);
    void migrateGuestSemesters(UUID userId, List<SemesterSaveRequest> requests);
    void deleteSemester(UUID userId, UUID semesterId);
    void deleteAllSemesters(UUID userId);
}

