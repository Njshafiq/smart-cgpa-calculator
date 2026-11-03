package com.smartcgpa.repository;

import com.smartcgpa.entity.AcademicRevisionHistoryEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface AcademicRevisionHistoryRepository extends JpaRepository<AcademicRevisionHistoryEntity, UUID> {
    List<AcademicRevisionHistoryEntity> findBySemesterIdOrderByChangedAtDesc(UUID semesterId);
    void deleteBySemesterId(UUID semesterId);
    void deleteBySemesterUserId(UUID userId);
}

