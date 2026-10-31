package com.smartcgpa.service.extractor;

import com.smartcgpa.dto.CreditSource;
import com.smartcgpa.dto.ExtractedSubjectDto;
import com.smartcgpa.dto.ExtractionResultDto;
import com.smartcgpa.service.ConfidenceEvaluator;
import com.smartcgpa.service.CurriculumLookupService;
import com.smartcgpa.service.FileStorageService;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.util.*;

/**
 * Generic layout-agnostic marksheet extractor.
 * Activated by the router when the legacy Anna University extractor yields no usable rows.
 */
@Component
public class GenericLayoutAgnosticExtractor implements DocumentExtractor {

    private final CurriculumLookupService curriculumLookupService;
    private final ConfidenceEvaluator confidenceEvaluator;
    private final FileStorageService fileStorageService;

    public GenericLayoutAgnosticExtractor(
            CurriculumLookupService curriculumLookupService,
            ConfidenceEvaluator confidenceEvaluator,
            FileStorageService fileStorageService
    ) {
        this.curriculumLookupService = curriculumLookupService;
        this.confidenceEvaluator = confidenceEvaluator;
        this.fileStorageService = fileStorageService;
    }

    @Override
    public String getExtractorId() {
        return "generic-layout-agnostic-extractor";
    }

    @Override
    public boolean canHandle(String mimeType, String originalFilename) {
        return true; // fallback capable of handling any document text
    }

    @Override
    public ExtractionResultDto extract(UUID userId, MultipartFile file) {
        // Implementation for router usage
        return extractEphemeral(file);
    }

    @Override
    public ExtractionResultDto extractEphemeral(MultipartFile file) {
        // Not used directly without rawText
        return parseRawText("", file.getOriginalFilename());
    }

    public ExtractionResultDto parseRawText(String rawText, String sourceFileName) {
        List<ExtractedSubjectDto> subjects = new ArrayList<>();
        Set<String> seenCodes = new HashSet<>();

        String[] lines = rawText.split("\\r?\\n");
        for (String line : lines) {
            LayoutAgnosticRowParser.ParsedRow row = LayoutAgnosticRowParser.parseLine(line);
            if (row != null && !seenCodes.contains(row.subjectCode())) {
                String originalCode = row.subjectCode();
                CurriculumCodeSnapper.SnappedResult snap = CurriculumCodeSnapper.snap(originalCode, curriculumLookupService, "2021");
                String finalCode = snap.resolvedCode();

                if (seenCodes.contains(finalCode)) continue;
                seenCodes.add(finalCode);

                String subjectName = row.subjectName();
                BigDecimal credits = row.credits();
                boolean needsConfirmation = snap.wasSnapped();
                String reason = snap.wasSnapped() ? "Code corrected from OCR text ('" + originalCode + "'); please confirm" : "";

                Optional<CurriculumLookupService.SubjectInfo> lookup = curriculumLookupService.lookupSubject("2021", finalCode);
                CreditSource creditSource;
                if (lookup.isPresent()) {
                    subjectName = lookup.get().subjectName();
                    BigDecimal verifiedCredits = lookup.get().defaultCredits();
                    if (credits == null) {
                        credits = verifiedCredits;
                        creditSource = CreditSource.VERIFIED;
                    } else {
                        creditSource = CreditSource.EXTRACTED;
                        if (credits.compareTo(verifiedCredits) != 0) {
                            needsConfirmation = true;
                            String diffMsg = "Extracted credits (" + credits + ") differ from curriculum (" + verifiedCredits + "); student verification required";
                            reason = reason.isEmpty() ? diffMsg : reason + "; " + diffMsg;
                        }
                    }
                } else {
                    creditSource = credits != null ? CreditSource.EXTRACTED : CreditSource.UNVERIFIED;
                    if (credits == null) {
                        needsConfirmation = true;
                        reason = reason.isEmpty() ? "Credits not found in curriculum; student verification required" : reason + "; Credits not found";
                    }
                }

                ConfidenceEvaluator.EvaluationResult eval = confidenceEvaluator.evaluateSubject(finalCode, row.grade(), credits, "2021");
                boolean finalConfirmation = needsConfirmation || eval.needsConfirmation() || credits == null;
                String finalReason = reason.isEmpty() ? eval.reason() : reason;

                subjects.add(new ExtractedSubjectDto(
                        finalCode,
                        subjectName,
                        credits,
                        row.grade(),
                        eval.score(),
                        finalConfirmation,
                        finalReason,
                        row.grade().equals("RA") || row.grade().equals("U"),
                        sourceFileName,
                        1,
                        creditSource
                ));
            }
        }

        BigDecimal overall = confidenceEvaluator.computeOverallConfidence(subjects);
        boolean reviewRequired = subjects.isEmpty() || subjects.stream().anyMatch(ExtractedSubjectDto::needsConfirmation);

        return new ExtractionResultDto(
                null,
                null,
                "Student",
                1,
                "2021",
                overall,
                reviewRequired,
                subjects,
                rawText
        );
    }
}

