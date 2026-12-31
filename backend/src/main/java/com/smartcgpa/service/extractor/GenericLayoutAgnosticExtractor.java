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
        // F3: dedupe only exact duplicates (code+grade+arrear flag+semester);
        // repeat codes in another section/with another grade are kept.
        Set<String> seenExactRows = new HashSet<>();
        Set<String> seenCodes = new HashSet<>();
        boolean inArrearSection = false;
        Integer detectedSemester = AcademicDocumentDetector.detectSemesterNumber(rawText);

        String detectedUniv = AcademicDocumentDetector.detectUniversityName(rawText);
        String detectedInst = AcademicDocumentDetector.detectInstitutionName(rawText);
        String detectedDept = AcademicDocumentDetector.detectDepartment(rawText);
        String detectedRegulation = AcademicDocumentDetector.detectRegulation(rawText);
        String detectedDegree = AcademicDocumentDetector.detectDegree(rawText);
        String detectedAcadYear = AcademicDocumentDetector.detectAcademicYear(rawText);
        String detectedExamPeriod = AcademicDocumentDetector.detectExaminationPeriod(rawText);
        boolean isExplicitOtherUniv = (detectedUniv != null && !detectedUniv.toLowerCase(Locale.ROOT).contains("anna"));
        boolean checkAnnaCurriculum = !isExplicitOtherUniv;
        if (detectedRegulation == null && checkAnnaCurriculum) {
            // Anna University marksheet with no regulation printed: assume
            // the current Regulation 2021. Department is never assumed.
            detectedRegulation = "2021";
        }
        boolean isAnnaUniv = (detectedUniv != null && detectedUniv.toLowerCase(Locale.ROOT).contains("anna"));

        String[] lines = rawText.split("\\r?\\n");
        for (String line : lines) {
            String lowerLine = line.toLowerCase(Locale.ROOT);
            if (lowerLine.contains("arrear") || lowerLine.contains("backlog")
                    || lowerLine.contains("supplementary")) {
                inArrearSection = true;
                continue;
            }
            if (lowerLine.contains("current semester") || lowerLine.contains("regular semester")) {
                inArrearSection = false;
                // A heading may also be a data line in rare layouts; fall through only
                // if it contains a grade-like row, otherwise skip it as a header.
                if (LayoutAgnosticRowParser.parseLine(line) == null) continue;
            }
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
                        CurriculumCodeSnapper.SnappedResult snap = CurriculumCodeSnapper.snap(originalCode, curriculumLookupService, detectedRegulation, detectedDept);
                        finalCode = snap.resolvedCode();
                        needsConfirmation = snap.wasSnapped();
                        reason = snap.wasSnapped() ? "Code corrected from OCR text ('" + originalCode + "'); please confirm" : "";
                    }

                    String exactKey = exactRowKey(finalCode, row.grade(), inArrearSection,
                            inArrearSection ? null : detectedSemester);
                    if (seenExactRows.contains(exactKey)) continue;
                    seenExactRows.add(exactKey);
                    if (seenCodes.contains(finalCode)) {
                        needsConfirmation = true;
                        reason = appendReason(reason, "Repeat subject code " + finalCode
                                + " in another section or with a different grade; kept as a separate observation, please confirm");
                    }
                    seenCodes.add(finalCode);
                } else {
                    // Handwritten row where code was empty but subjectName is present
                    if (checkAnnaCurriculum) {
                        Optional<CurriculumLookupService.SubjectInfo> nameMatch = curriculumLookupService.lookupSubjectByName(detectedRegulation, detectedDept, subjectName);
                        if (nameMatch.isPresent()) {
                            finalCode = nameMatch.get().subjectCode();
                            String exactKey = exactRowKey(finalCode, row.grade(), inArrearSection,
                                    inArrearSection ? null : detectedSemester);
                            if (seenExactRows.contains(exactKey)) continue;
                            seenExactRows.add(exactKey);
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
                    Optional<CurriculumLookupService.SubjectInfo> lookup = curriculumLookupService.lookupSubject(detectedRegulation, detectedDept, finalCode);
                    if (lookup.isPresent()) {
                        if (com.smartcgpa.service.resolver.impl.AcademicDataResolverImpl
                                .namesClearlyMismatch(subjectName, lookup.get().subjectName())) {
                            needsConfirmation = true;
                            reason = appendReason(reason, "Extracted name '" + subjectName
                                    + "' does not match curriculum name '" + lookup.get().subjectName()
                                    + "' for code " + finalCode + "; please confirm");
                        }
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

                ConfidenceEvaluator.EvaluationResult eval = confidenceEvaluator.evaluateSubject(finalCode, row.grade(), credits, checkAnnaCurriculum ? detectedRegulation : null);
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
                        row.totalMarks(),
                        inArrearSection ? null : detectedSemester,
                        inArrearSection
                ));
            }
        }

        BigDecimal overall = confidenceEvaluator.computeOverallConfidence(subjects);
        boolean reviewRequired = subjects.isEmpty() || subjects.stream().anyMatch(ExtractedSubjectDto::needsConfirmation);
        int finalSem = detectedSemester != null ? detectedSemester : 1;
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

    private static String exactRowKey(String code, String grade, boolean isArrear, Integer originalSemester) {
        return code.toUpperCase(Locale.ROOT) + "|" + (grade != null ? grade.toUpperCase(Locale.ROOT) : "")
                + "|" + isArrear + "|" + originalSemester;
    }

    private static String appendReason(String existing, String addition) {
        if (existing == null || existing.isBlank()) return addition;
        return existing.contains(addition) ? existing : existing + "; " + addition;
    }
}
