package com.smartcgpa.service;

import com.smartcgpa.dto.ExtractionResultDto;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

public interface MarksheetExtractionService {
    ExtractionResultDto processMarksheet(UUID userId, MultipartFile file);
    ExtractionResultDto processMarksheet(UUID userId, MultipartFile file, boolean aiConsent);
    ExtractionResultDto processEphemeralMarksheet(MultipartFile file);
    ExtractionResultDto processEphemeralMarksheet(MultipartFile file, boolean aiConsent);
}
