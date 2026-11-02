package com.smartcgpa.repository;

import com.smartcgpa.entity.SemesterEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface SemesterRepository extends JpaRepository<SemesterEntity, UUID> {
    List<SemesterEntity> findByUserIdOrderBySemesterNumberAsc(UUID userId);
    Optional<SemesterEntity> findByUserIdAndSemesterNumber(UUID userId, Integer semesterNumber);
}

