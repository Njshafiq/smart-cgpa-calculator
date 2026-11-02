package com.smartcgpa.controller;

import com.smartcgpa.dto.CurriculumEvidenceDto;
import com.smartcgpa.service.evidence.CurriculumEvidenceRepository;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Optional;
import java.util.concurrent.TimeUnit;

@RestController
@RequestMapping("/api/curriculum")
public class CurriculumEvidenceController {

    private final CurriculumEvidenceRepository evidenceRepository;

    public CurriculumEvidenceController(CurriculumEvidenceRepository evidenceRepository) {
        this.evidenceRepository = evidenceRepository;
    }

    @GetMapping("/evidence")
    public ResponseEntity<CurriculumEvidenceDto> getEvidence(
            @RequestParam(required = false, defaultValue = "Anna University") String university,
            @RequestParam(required = false, defaultValue = "2021") String regulation,
            @RequestParam(required = false, defaultValue = "CSE") String department,
            @RequestParam String subjectCode,
            @RequestParam(required = false) Integer semester
    ) {
        Optional<CurriculumEvidenceDto> evidence = evidenceRepository.findEvidence(
                university, regulation, department, subjectCode, semester
        );

        return evidence.map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND).build());
    }

    @GetMapping(value = "/page-image", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> getPageImage(
            @RequestParam String document,
            @RequestParam int page,
            @RequestParam(required = false, defaultValue = "150") int dpi
    ) {
        try {
            if (!evidenceRepository.hasDocument(document)) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
            }

            byte[] imageBytes = evidenceRepository.renderPageImage(document, page, dpi);

            return ResponseEntity.ok()
                    .cacheControl(CacheControl.maxAge(1, TimeUnit.DAYS).cachePublic())
                    .contentType(MediaType.IMAGE_PNG)
                    .body(imageBytes);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).build();
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }
}

