package com.smartcgpa.repository;

import com.smartcgpa.entity.MarksheetUploadEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface MarksheetUploadRepository extends JpaRepository<MarksheetUploadEntity, UUID> {
    List<MarksheetUploadEntity> findByUserIdOrderByCreatedAtDesc(UUID userId);
}

