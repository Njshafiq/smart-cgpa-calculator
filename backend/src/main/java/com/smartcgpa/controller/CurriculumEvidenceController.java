package com.smartcgpa.controller;

import com.smartcgpa.dto.CurriculumEvidenceDto;
import com.smartcgpa.dto.SubjectSearchResultDto;
import com.smartcgpa.service.CurriculumLookupService;
import com.smartcgpa.service.evidence.CurriculumEvidenceRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.concurrent.TimeUnit;

@RestController
@RequestMapping("/api/curriculum")
public class CurriculumEvidenceController {

    private final CurriculumEvidenceRepository evidenceRepository;
    private final CurriculumLookupService curriculumLookupService;

    public CurriculumEvidenceController(CurriculumEvidenceRepository evidenceRepository) {
        this(evidenceRepository, null);
    }

    @Autowired
    public CurriculumEvidenceController(CurriculumEvidenceRepository evidenceRepository,
                                        @Autowired(required = false) CurriculumLookupService curriculumLookupService) {
        this.evidenceRepository = evidenceRepository;
        this.curriculumLookupService = curriculumLookupService;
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

    @GetMapping("/search")
    public ResponseEntity<List<SubjectSearchResultDto>> searchSubjects(
            @RequestParam(required = false, defaultValue = "2021") String regulation,
            @RequestParam(required = false) String department,
            @RequestParam String query
    ) {
        if (query == null || query.trim().length() < 2 || curriculumLookupService == null) {
            return ResponseEntity.ok(List.of());
        }

        String normalizedQuery = query.trim().toLowerCase(Locale.ROOT);
        Collection<CurriculumLookupService.SubjectInfo> all = curriculumLookupService.getAllSubjects(regulation);

        List<SubjectSearchResultDto> matches = all.stream()
                .filter(s -> {
                    String code = s.subjectCode() != null ? s.subjectCode().toLowerCase(Locale.ROOT) : "";
                    String name = s.subjectName() != null ? s.subjectName().toLowerCase(Locale.ROOT) : "";
                    return code.contains(normalizedQuery) || name.contains(normalizedQuery);
                })
                .sorted(Comparator.comparing((CurriculumLookupService.SubjectInfo s) -> {
                    String code = s.subjectCode() != null ? s.subjectCode().toLowerCase(Locale.ROOT) : "";
                    String name = s.subjectName() != null ? s.subjectName().toLowerCase(Locale.ROOT) : "";
                    if (code.equals(normalizedQuery)) return 0;
                    if (code.startsWith(normalizedQuery)) return 1;
                    if (name.startsWith(normalizedQuery)) return 2;
                    return 3;
                }).thenComparing(CurriculumLookupService.SubjectInfo::subjectCode))
                .limit(10)
                .map(s -> new SubjectSearchResultDto(
                        s.subjectCode(),
                        s.subjectName(),
                        s.defaultCredits(),
                        s.category(),
                        s.semester(),
                        s.department(),
                        s.isVerified()
                ))
                .toList();

        return ResponseEntity.ok(matches);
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

