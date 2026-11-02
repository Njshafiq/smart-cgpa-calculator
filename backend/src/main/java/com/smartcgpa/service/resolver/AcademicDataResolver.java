package com.smartcgpa.service.resolver;

import com.smartcgpa.dto.ExtractedSubjectDto;
import com.smartcgpa.dto.RawVisionObservationDto;
import com.smartcgpa.dto.VisionSubjectObservationDto;

import java.util.List;

/**
 * Resolves academic document observations (from PDFBox, Tesseract, or Vision AI)
 * against official university curriculum records.
 *
 * <p>Core responsibilities:</p>
 * <ul>
 *   <li>Exact subject-code matching has highest priority.</li>
 *   <li>Considers university, regulation, department, and semester.</li>
 *   <li>Never invents subject codes, names, grades, or credits.</li>
 *   <li>Preserves extracted values, including explicit zero credits.</li>
 *   <li>Missing credits remain null; distinguishes null credits from legitimate zero-credit subjects.</li>
 *   <li>Conflicting extracted and curriculum credits are flagged with discrepancy warnings.</li>
 *   <li>Unknown subject codes remain unverified.</li>
 *   <li>Fuzzy matching may suggest candidate corrections but never silently replaces ambiguous codes.</li>
 *   <li>Only verified official curriculum records can establish {@code CreditSource.VERIFIED}.</li>
 *   <li>AI vision observations remain unverified until independently validated against the curriculum.</li>
 *   <li>Never calculates SGPA or CGPA.</li>
 * </ul>
 */
public interface AcademicDataResolver {

    record ResolutionContext(
            String university,
            String regulationYear,
            String department,
            Integer semester
    ) {
        public static ResolutionContext defaultContext() {
            return new ResolutionContext("Anna University", "2021", "CSE", null);
        }

        public static ResolutionContext of(String regulationYear) {
            return new ResolutionContext("Anna University", regulationYear != null ? regulationYear : "2021", "CSE", null);
        }

        public static ResolutionContext of(String university, String regulationYear, String department, Integer semester) {
            return new ResolutionContext(
                    university != null ? university : "Anna University",
                    regulationYear != null ? regulationYear : "2021",
                    department,
                    semester
            );
        }
    }

    /**
     * Resolves an individual extracted subject against official curriculum standards.
     *
     * @param extracted the extracted subject observation
     * @param context   the document and academic context
     * @return fully resolved subject with verified/unverified credit status and discrepancy flags
     */
    ExtractedSubjectDto resolveSubject(ExtractedSubjectDto extracted, ResolutionContext context);

    /**
     * Resolves a list of extracted subjects against official curriculum standards.
     *
     * @param subjects list of extracted subjects
     * @param context  the document and academic context
     * @return list of resolved subjects
     */
    List<ExtractedSubjectDto> resolveSubjects(List<ExtractedSubjectDto> subjects, ResolutionContext context);

    /**
     * Resolves a single vision subject observation (e.g. from GeminiVisionProvider).
     * All vision fields are strictly unverified until validated against official curriculum.
     *
     * @param visionSubject the raw observation
     * @param context       the document context
     * @return standardized ExtractedSubjectDto
     */
    ExtractedSubjectDto resolveVisionSubject(VisionSubjectObservationDto visionSubject, ResolutionContext context);

    /**
     * Resolves all subject observations from a vision extraction result.
     *
     * @param visionResult the raw vision output
     * @param context      the document context
     * @return list of standardized ExtractedSubjectDtos
     */
    List<ExtractedSubjectDto> resolveVisionObservations(RawVisionObservationDto visionResult, ResolutionContext context);
}

