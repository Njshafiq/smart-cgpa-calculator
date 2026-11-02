package com.smartcgpa.service.evidence;

import com.smartcgpa.dto.CurriculumEvidenceDto;

import java.util.Optional;

/**
 * Authoritative repository for official curriculum evidence extracted from
 * accredited university syllabus and regulation PDF documents.
 */
public interface CurriculumEvidenceRepository {

    /**
     * Finds official curriculum evidence for a given subject code and academic context.
     *
     * @param university     the university name (e.g., "Anna University")
     * @param regulation     the regulation year (e.g., "2021" or "2017")
     * @param department     the department (e.g., "CSE" or "IT")
     * @param subjectCode    the subject code (e.g., "MX3089", "OBT351", "CCS341")
     * @param semester       optional semester number
     * @return Optional containing verified curriculum evidence, or empty if not backed by official PDF
     */
    Optional<CurriculumEvidenceDto> findEvidence(
            String university,
            String regulation,
            String department,
            String subjectCode,
            Integer semester
    );

    /**
     * Renders a specific page from an official curriculum PDF as PNG or JPEG image bytes.
     *
     * @param documentFilename relative filename of the official source document (e.g., "R2021_CSE_Revised.pdf")
     * @param pageNumber       1-based page number
     * @param dpi              rendering resolution (e.g., 150)
     * @return rendered image bytes
     */
    byte[] renderPageImage(String documentFilename, int pageNumber, int dpi);

    /**
     * Checks if an official curriculum document exists and is readable.
     *
     * @param documentFilename filename to verify
     * @return true if valid and accessible
     */
    boolean hasDocument(String documentFilename);
}

