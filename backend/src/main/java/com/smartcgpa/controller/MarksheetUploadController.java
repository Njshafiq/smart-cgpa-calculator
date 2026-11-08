package com.smartcgpa.controller;

import com.smartcgpa.dto.ExtractionResultDto;
import com.smartcgpa.security.SecurityUtils;
import com.smartcgpa.service.MarksheetExtractionService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

@RestController
@RequestMapping("/api/marksheet")
public class MarksheetUploadController {

    private final MarksheetExtractionService marksheetExtractionService;

    public MarksheetUploadController(MarksheetExtractionService marksheetExtractionService) {
        this.marksheetExtractionService = marksheetExtractionService;
    }

    @PostMapping("/upload")
    public ResponseEntity<ExtractionResultDto> uploadMarksheet(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "aiConsent", required = false, defaultValue = "false") boolean aiConsent
    ) {
        UUID currentUserId = SecurityUtils.getCurrentUserId();
        ExtractionResultDto result = marksheetExtractionService.processMarksheet(currentUserId, file, aiConsent);
        return ResponseEntity.ok(result);
    }

    @PostMapping("/parse-guest")
    public ResponseEntity<ExtractionResultDto> parseGuestMarksheet(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "aiConsent", required = false, defaultValue = "false") boolean aiConsent
    ) {
        ExtractionResultDto result = marksheetExtractionService.processEphemeralMarksheet(file, aiConsent);
        return ResponseEntity.ok(result);
    }
}
