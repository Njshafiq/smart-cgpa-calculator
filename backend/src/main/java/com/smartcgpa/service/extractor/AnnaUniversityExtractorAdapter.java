package com.smartcgpa.service.extractor;

import com.smartcgpa.dto.ExtractionResultDto;
import com.smartcgpa.service.MarksheetExtractionService;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

/**
 * Adapter wrapping the existing Anna University marksheet extraction implementation.
 * Preserves 100% of existing behavior and ensures identical output.
 */
@Component
public class AnnaUniversityExtractorAdapter implements DocumentExtractor {

    private final MarksheetExtractionService delegateService;

    public AnnaUniversityExtractorAdapter(MarksheetExtractionService delegateService) {
        this.delegateService = delegateService;
    }

    @Override
    public String getExtractorId() {
        return "anna-university-legacy-adapter";
    }

    @Override
    public boolean canHandle(String mimeType, String originalFilename) {
        return mimeType != null && (
                mimeType.equals("application/pdf") ||
                mimeType.equals("image/png") ||
                mimeType.equals("image/jpeg") ||
                mimeType.equals("image/jpg")
        );
    }

    @Override
    public ExtractionResultDto extract(UUID userId, MultipartFile file) {
        return delegateService.processMarksheet(userId, file);
    }

    @Override
    public ExtractionResultDto extractEphemeral(MultipartFile file) {
        return delegateService.processEphemeralMarksheet(file);
    }
}

