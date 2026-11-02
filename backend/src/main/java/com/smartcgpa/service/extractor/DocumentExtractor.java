package com.smartcgpa.service.extractor;

import com.smartcgpa.dto.ExtractionResultDto;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

/**
 * Common document extractor interface allowing multiple extraction strategies to coexist.
 */
public interface DocumentExtractor {

    /**
     * Unique identifier for this extractor implementation.
     */
    String getExtractorId();

    /**
     * Determines whether this extractor can process the given document.
     */
    boolean canHandle(String mimeType, String originalFilename);

    /**
     * Extracts academic results for a persistent user upload.
     */
    ExtractionResultDto extract(UUID userId, MultipartFile file);

    /**
     * Extracts academic results for an ephemeral guest upload.
     */
    ExtractionResultDto extractEphemeral(MultipartFile file);
}

