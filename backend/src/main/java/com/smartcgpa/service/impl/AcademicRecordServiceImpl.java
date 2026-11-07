package com.smartcgpa.service.impl;

import com.smartcgpa.dto.SemesterResponseDto;
import com.smartcgpa.dto.SemesterSaveRequest;
import com.smartcgpa.dto.SubjectSaveDto;
import com.smartcgpa.entity.AcademicRevisionHistoryEntity;
import com.smartcgpa.entity.SemesterEntity;
import com.smartcgpa.entity.SubjectEntity;
import com.smartcgpa.entity.UserEntity;
import com.smartcgpa.repository.AcademicRevisionHistoryRepository;
import com.smartcgpa.repository.SemesterRepository;
import com.smartcgpa.repository.SubjectRepository;
import com.smartcgpa.repository.UserRepository;
import com.smartcgpa.service.AcademicRecordService;
import com.smartcgpa.service.CalculationService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

@Service
public class AcademicRecordServiceImpl implements AcademicRecordService {

    private final SemesterRepository semesterRepository;
    private final SubjectRepository subjectRepository;
    private final UserRepository userRepository;
    private final AcademicRevisionHistoryRepository revisionRepository;
    private final CalculationService calculationService;

    public AcademicRecordServiceImpl(
            SemesterRepository semesterRepository,
            SubjectRepository subjectRepository,
            UserRepository userRepository,
            AcademicRevisionHistoryRepository revisionRepository,
            CalculationService calculationService
    ) {
        this.semesterRepository = semesterRepository;
        this.subjectRepository = subjectRepository;
        this.userRepository = userRepository;
        this.revisionRepository = revisionRepository;
        this.calculationService = calculationService;
    }

    @Override
    @Transactional
    public SemesterResponseDto saveSemester(UUID userId, SemesterSaveRequest request) {
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

        Optional<SemesterEntity> existingOpt = semesterRepository.findByUserIdAndSemesterNumber(userId, request.semesterNumber());

        SemesterEntity semester;
        if (existingOpt.isPresent()) {
            if (!request.forceOverwrite()) {
                throw new IllegalStateException("Semester " + request.semesterNumber() + " already exists. Use forceOverwrite=true to update.");
            }
            semester = existingOpt.get();

            // Log revision history before overwriting
            AcademicRevisionHistoryEntity rev = new AcademicRevisionHistoryEntity();
            rev.setSemester(semester);
            rev.setPreviousSgpa(semester.getSgpa());
            rev.setNewSgpa(request.sgpa());
            rev.setPreviousCgpa(semester.getCgpa());
            rev.setNewCgpa(request.sgpa());
            rev.setReason("Explicit user update with forceOverwrite=true");
            revisionRepository.save(rev);

            // remove old subjects
            subjectRepository.deleteAll(semester.getSubjects());
            semester.getSubjects().clear();
        } else {
            semester = new SemesterEntity();
            semester.setUser(user);
            semester.setSemesterNumber(request.semesterNumber());
        }

        semester.setRegulationYear(request.regulationYear());
        semester.setSgpa(request.sgpa());
        semester.setCgpa(request.sgpa()); // updated on recalculation
        semester.setTotalCreditsRegistered(request.totalCreditsRegistered());
        semester.setTotalCreditsEarned(request.totalCreditsEarned());
        semester = semesterRepository.save(semester);

        if (request.subjects() != null) {
            List<SubjectEntity> subjectEntities = new ArrayList<>();
            for (SubjectSaveDto s : request.subjects()) {
                SubjectEntity sub = new SubjectEntity();
                sub.setSemester(semester);
                sub.setSubjectCode(s.subjectCode());
                sub.setSubjectName(s.subjectName());
                sub.setCredits(s.credits());
                sub.setGrade(s.grade());
                sub.setGradePoints(calculationService.getGradePoint(request.regulationYear(), s.grade()));
                sub.setAttemptNumber(s.attemptNumber() != null ? s.attemptNumber() : 1);
                boolean isPass = calculationService.isPassGrade(request.regulationYear(), s.grade());
                sub.setIsBacklog(!isPass);
                sub.setIsCleared(isPass);
                subjectEntities.add(sub);
            }
            if (semester.getSubjects() == null) {
                semester.setSubjects(new ArrayList<>());
            } else {
                semester.getSubjects().clear();
            }
            semester.getSubjects().addAll(subjectEntities);
            subjectRepository.saveAll(subjectEntities);
            semester = semesterRepository.save(semester);
        }

        recalculateCgpaForUser(userId, request.regulationYear());

        return mapToDto(semester);
    }

    @Override
    @Transactional(readOnly = true)
    public List<SemesterResponseDto> getSemesters(UUID userId) {
        return semesterRepository.findByUserIdOrderBySemesterNumberAsc(userId).stream()
                .map(this::mapToDto)
                .toList();
    }

    @Override
    @Transactional
    public void migrateGuestSemesters(UUID userId, List<SemesterSaveRequest> requests) {
        if (requests == null) return;
        for (SemesterSaveRequest req : requests) {
            saveSemester(userId, req);
        }
    }

    @Override
    @Transactional
    public void deleteSemester(UUID userId, UUID semesterId) {
        SemesterEntity semester = semesterRepository.findById(semesterId)
                .orElseThrow(() -> new IllegalArgumentException("Semester not found: " + semesterId));

        if (!semester.getUser().getId().equals(userId)) {
            throw new org.springframework.security.access.AccessDeniedException("Access denied: cannot delete another user's semester record");
        }

        String regulation = semester.getRegulationYear();
        revisionRepository.deleteBySemesterId(semesterId);
        semesterRepository.delete(semester);

        recalculateCgpaForUser(userId, regulation);
    }

    @Override
    @Transactional
    public void deleteAllSemesters(UUID userId) {
        revisionRepository.deleteBySemesterUserId(userId);
        List<SemesterEntity> semesters = semesterRepository.findByUserIdOrderBySemesterNumberAsc(userId);
        semesterRepository.deleteAll(semesters);
    }

    private void recalculateCgpaForUser(UUID userId, String regulation) {
        List<SemesterEntity> semesters = semesterRepository.findByUserIdOrderBySemesterNumberAsc(userId);
        BigDecimal runningRegistered = BigDecimal.ZERO;
        BigDecimal runningPoints = BigDecimal.ZERO;

        for (SemesterEntity sem : semesters) {
            if (sem.getSubjects() != null) {
                for (SubjectEntity sub : sem.getSubjects()) {
                    if (sub.getCredits() != null && sub.getCredits().compareTo(BigDecimal.ZERO) > 0) {
                        runningRegistered = runningRegistered.add(sub.getCredits());
                        runningPoints = runningPoints.add(sub.getCredits().multiply(BigDecimal.valueOf(sub.getGradePoints())));
                    }
                }
            }

            if (runningRegistered.compareTo(BigDecimal.ZERO) > 0) {
                BigDecimal cgpa = runningPoints.divide(runningRegistered, 2, RoundingMode.HALF_UP);
                sem.setCgpa(cgpa);
                semesterRepository.save(sem);
            }
        }
    }


    private SemesterResponseDto mapToDto(SemesterEntity entity) {
        List<SubjectSaveDto> subjectDtos = entity.getSubjects() == null ? List.of() :
                entity.getSubjects().stream().map(s -> new SubjectSaveDto(
                        s.getSubjectCode(),
                        s.getSubjectName(),
                        s.getCredits(),
                        s.getGrade(),
                        s.getAttemptNumber(),
                        s.getIsBacklog(),
                        s.getIsCleared()
                )).toList();

        return new SemesterResponseDto(
                entity.getId(),
                entity.getSemesterNumber(),
                entity.getRegulationYear(),
                entity.getSgpa(),
                entity.getCgpa(),
                entity.getTotalCreditsRegistered(),
                entity.getTotalCreditsEarned(),
                subjectDtos
        );
    }
}