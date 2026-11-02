package com.smartcgpa.repository;

import com.smartcgpa.entity.CurriculumVersionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface CurriculumVersionRepository extends JpaRepository<CurriculumVersionEntity, UUID> {
    List<CurriculumVersionEntity> findByDepartmentId(UUID departmentId);
    Optional<CurriculumVersionEntity> findByDepartmentIdAndRegulationYear(UUID departmentId, String regulationYear);
}

