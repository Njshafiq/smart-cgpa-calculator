package com.smartcgpa.repository;

import com.smartcgpa.entity.DepartmentEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface DepartmentRepository extends JpaRepository<DepartmentEntity, UUID> {
    List<DepartmentEntity> findByUniversityId(UUID universityId);
    Optional<DepartmentEntity> findByUniversityIdAndDepartmentCode(UUID universityId, String departmentCode);
}

