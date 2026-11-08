package com.smartcgpa.controller;

import com.smartcgpa.dto.SemesterResponseDto;
import com.smartcgpa.dto.SemesterSaveRequest;
import com.smartcgpa.entity.AcademicRevisionHistoryEntity;
import com.smartcgpa.repository.AcademicRevisionHistoryRepository;
import com.smartcgpa.security.SecurityUtils;
import com.smartcgpa.service.AcademicRecordService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/records")
@Validated
public class AcademicRecordController {

    private final AcademicRecordService academicRecordService;
    private final AcademicRevisionHistoryRepository revisionRepository;
    private final com.smartcgpa.repository.SemesterRepository semesterRepository;

    public AcademicRecordController(
            AcademicRecordService academicRecordService,
            AcademicRevisionHistoryRepository revisionRepository,
            com.smartcgpa.repository.SemesterRepository semesterRepository
    ) {
        this.academicRecordService = academicRecordService;
        this.revisionRepository = revisionRepository;
        this.semesterRepository = semesterRepository;
    }

    @PostMapping("/semesters")
    public ResponseEntity<SemesterResponseDto> saveSemester(@Valid @RequestBody SemesterSaveRequest request) {
        UUID currentUserId = SecurityUtils.getCurrentUserId();
        SemesterResponseDto saved = academicRecordService.saveSemester(currentUserId, request);
        return ResponseEntity.ok(saved);
    }

    @GetMapping("/semesters")
    public ResponseEntity<List<SemesterResponseDto>> getSemesters() {
        UUID currentUserId = SecurityUtils.getCurrentUserId();
        List<SemesterResponseDto> list = academicRecordService.getSemesters(currentUserId);
        return ResponseEntity.ok(list);
    }

    @GetMapping("/semesters/{id}")
    public ResponseEntity<SemesterResponseDto> getSemesterById(@PathVariable UUID id) {
        UUID currentUserId = SecurityUtils.getCurrentUserId();
        return semesterRepository.findById(id)
                .map(sem -> {
                    if (!sem.getUser().getId().equals(currentUserId)) {
                        return ResponseEntity.status(org.springframework.http.HttpStatus.FORBIDDEN).<SemesterResponseDto>build();
                    }
                    return ResponseEntity.ok(new SemesterResponseDto(
                            sem.getId(),
                            sem.getSemesterNumber(),
                            sem.getRegulationYear(),
                            sem.getSgpa(),
                            sem.getCgpa(),
                            sem.getTotalCreditsRegistered(),
                            sem.getTotalCreditsEarned()
                    ));
                })
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/migrate")
    public ResponseEntity<Void> migrateGuestData(@RequestBody List<@Valid SemesterSaveRequest> requests) {
        UUID currentUserId = SecurityUtils.getCurrentUserId();
        academicRecordService.migrateGuestSemesters(currentUserId, requests);
        return ResponseEntity.ok().build();
    }

    @GetMapping("/semesters/{id}/revisions")
    public ResponseEntity<List<AcademicRevisionHistoryEntity>> getRevisions(@PathVariable UUID id) {
        UUID currentUserId = SecurityUtils.getCurrentUserId();
        return semesterRepository.findById(id)
                .map(sem -> {
                    if (!sem.getUser().getId().equals(currentUserId)) {
                        return ResponseEntity.status(org.springframework.http.HttpStatus.FORBIDDEN).<List<AcademicRevisionHistoryEntity>>build();
                    }
                    List<AcademicRevisionHistoryEntity> list = revisionRepository.findBySemesterIdOrderByChangedAtDesc(id);
                    return ResponseEntity.ok(list);
                })
                .orElse(ResponseEntity.notFound().build());
    }

    @DeleteMapping("/semesters/{id}")
    public ResponseEntity<Void> deleteSemester(@PathVariable UUID id) {
        UUID currentUserId = SecurityUtils.getCurrentUserId();
        academicRecordService.deleteSemester(currentUserId, id);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/history")
    public ResponseEntity<Void> deleteAllHistory() {
        UUID currentUserId = SecurityUtils.getCurrentUserId();
        academicRecordService.deleteAllSemesters(currentUserId);
        return ResponseEntity.noContent().build();
    }
}
