package com.smartcgpa.repository;

import com.smartcgpa.entity.MarksheetFieldExtractionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface MarksheetFieldExtractionRepository extends JpaRepository<MarksheetFieldExtractionEntity, UUID> {
    List<MarksheetFieldExtractionEntity> findByUploadId(UUID uploadId);
}

