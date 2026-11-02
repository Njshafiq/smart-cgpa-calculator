package com.smartcgpa.repository;

import com.smartcgpa.entity.CurriculumSubjectEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface CurriculumSubjectRepository extends JpaRepository<CurriculumSubjectEntity, UUID> {
    List<CurriculumSubjectEntity> findByCurriculumVersionIdAndSemesterNumber(UUID curriculumVersionId, Integer semesterNumber);
    Optional<CurriculumSubjectEntity> findByCurriculumVersionIdAndSubjectCode(UUID curriculumVersionId, String subjectCode);
}

