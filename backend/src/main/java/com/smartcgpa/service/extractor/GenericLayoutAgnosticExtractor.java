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
        return extractEphemeral(file);
    }

    @Override
    public ExtractionResultDto extractEphemeral(MultipartFile file) {
        return parseRawText("", file.getOriginalFilename());
    }

    public ExtractionResultDto parseRawText(String rawText, String sourceFileName) {
        List<ExtractedSubjectDto> subjects = new ArrayList<>();
        Set<String> seenCodes = new HashSet<>();

        String detectedUniv = AcademicDocumentDetector.detectUniversityName(rawText);
        String detectedInst = AcademicDocumentDetector.detectInstitutionName(rawText);
        String detectedDept = AcademicDocumentDetector.detectDepartment(rawText);
        String detectedDegree = AcademicDocumentDetector.detectDegree(rawText);
        String detectedAcadYear = AcademicDocumentDetector.detectAcademicYear(rawText);
        String detectedExamPeriod = AcademicDocumentDetector.detectExaminationPeriod(rawText);
        boolean isExplicitOtherUniv = (detectedUniv != null && !detectedUniv.toLowerCase(Locale.ROOT).contains("anna"));
        boolean checkAnnaCurriculum = !isExplicitOtherUniv;
        boolean isAnnaUniv = (detectedUniv != null && detectedUniv.toLowerCase(Locale.ROOT).contains("anna"));

        String[] lines = rawText.split("\\r?\\n");
        for (String line : lines) {
            LayoutAgnosticRowParser.ParsedRow row = LayoutAgnosticRowParser.parseLine(line);
            if (row != null) {
                String originalCode = row.subjectCode();
                String finalCode = originalCode;
                String subjectName = row.subjectName();
                BigDecimal credits = row.credits();
                boolean needsConfirmation = false;
                String reason = "";

                if (!originalCode.isEmpty()) {
                    if (checkAnnaCurriculum) {
                        CurriculumCodeSnapper.SnappedResult snap = CurriculumCodeSnapper.snap(originalCode, curriculumLookupService, "2021");
                        finalCode = snap.resolvedCode();
                        needsConfirmation = snap.wasSnapped();
                        reason = snap.wasSnapped() ? "Code corrected from OCR text ('" + originalCode + "'); please confirm" : "";
                    }

                    if (seenCodes.contains(finalCode)) continue;
                    seenCodes.add(finalCode);
                } else {
                    // Handwritten row where code was empty but subjectName is present
                    if (checkAnnaCurriculum) {
                        Optional<CurriculumLookupService.SubjectInfo> nameMatch = curriculumLookupService.lookupSubjectByName("2021", subjectName);
                        if (nameMatch.isPresent()) {
                            finalCode = nameMatch.get().subjectCode();
                            if (seenCodes.contains(finalCode)) continue;
                            seenCodes.add(finalCode);

                            subjectName = nameMatch.get().subjectName();
                            credits = nameMatch.get().defaultCredits();
                            needsConfirmation = true;
                            reason = "Subject code suggested from name ('" + row.subjectName() + "' -> " + finalCode + "); please confirm";
                        } else {
                            finalCode = "";
                            needsConfirmation = true;
                            reason = "Subject code could not be determined; student verification required";
                        }
                    } else {
                        finalCode = "";
                        needsConfirmation = true;
                        reason = "Subject code could not be determined; student verification required";
                    }
                }

                CreditSource creditSource;
                if (checkAnnaCurriculum && !finalCode.isEmpty()) {
                    Optional<CurriculumLookupService.SubjectInfo> lookup = curriculumLookupService.lookupSubject("2021", finalCode);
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
                } else {
                    creditSource = credits != null ? CreditSource.EXTRACTED : CreditSource.UNVERIFIED;
                    if (subjectName == null || subjectName.isBlank()) {
                        subjectName = finalCode.isEmpty() ? "Unknown Subject" : "Subject " + finalCode;
                    }
                    if (credits == null) {
                        needsConfirmation = true;
                        reason = reason.isEmpty() ? "Credits not found on document; student verification required" : reason;
                    }
                }

                ConfidenceEvaluator.EvaluationResult eval = confidenceEvaluator.evaluateSubject(finalCode, row.grade(), credits, checkAnnaCurriculum ? "2021" : null);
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
                        "RA".equalsIgnoreCase(row.grade()) || "U".equalsIgnoreCase(row.grade()) || "FAIL".equalsIgnoreCase(row.status()),
                        sourceFileName,
                        1,
                        creditSource,
                        null,
                        row.status(),
                        row.internalMarks(),
                        row.externalMarks(),
                        row.totalMarks()
                ));
            }
        }

        BigDecimal overall = confidenceEvaluator.computeOverallConfidence(subjects);
        boolean reviewRequired = subjects.isEmpty() || subjects.stream().anyMatch(ExtractedSubjectDto::needsConfirmation);
        Integer detectedSem = AcademicDocumentDetector.detectSemesterNumber(rawText);
        int finalSem = detectedSem != null ? detectedSem : 1;
        boolean isAcademic = AcademicDocumentDetector.hasAcademicSignals(rawText) || !subjects.isEmpty();

        return new ExtractionResultDto(
                null,
                null,
                null,
                finalSem,
                isAnnaUniv ? "2021" : null,
                overall,
                reviewRequired,
                subjects,
                rawText,
                isAcademic,
                detectedUniv,
                detectedInst,
                detectedDept,
                detectedDegree,
                null,
                detectedAcadYear,
                detectedExamPeriod
        );
    }
}
