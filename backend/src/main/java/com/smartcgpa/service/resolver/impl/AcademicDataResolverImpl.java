package com.smartcgpa.service.resolver.impl;

import com.smartcgpa.dto.CreditSource;
import com.smartcgpa.dto.CurriculumEvidenceDto;
import com.smartcgpa.dto.ExtractedSubjectDto;
import com.smartcgpa.dto.RawVisionObservationDto;
import com.smartcgpa.dto.VisionSubjectObservationDto;
import com.smartcgpa.service.ConfidenceEvaluator;
import com.smartcgpa.service.CurriculumLookupService;
import com.smartcgpa.service.resolver.AcademicDataResolver;
import com.smartcgpa.service.evidence.CurriculumEvidenceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.*;

@Service
public class AcademicDataResolverImpl implements AcademicDataResolver {

    private static final Logger log = LoggerFactory.getLogger(AcademicDataResolverImpl.class);

    private final CurriculumLookupService curriculumLookupService;
    private final ConfidenceEvaluator confidenceEvaluator;
    private final CurriculumEvidenceRepository evidenceRepository;

    private static final String[] KNOWN_CURRICULUM_CODES = {
            "HS3152", "MA3151", "PH3151", "CY3151", "GE3151",
            "HS3252", "MA3251", "CS3251", "GE3251", "GE3252",
            "CCS341", "CCS345", "CCS354", "CCS355", "CCS356", "CCW331",
            "IT3681", "CCS372", "CS3691", "MX3089", "OBT351",
            "CS3352", "CB3491", "CS3551",
            "HS8151", "MA8151", "PH8151", "GE8151"
    };

    public AcademicDataResolverImpl(CurriculumLookupService curriculumLookupService,
                                   ConfidenceEvaluator confidenceEvaluator) {
        this(curriculumLookupService, confidenceEvaluator, null);
    }

    @Autowired
    public AcademicDataResolverImpl(CurriculumLookupService curriculumLookupService,
                                   ConfidenceEvaluator confidenceEvaluator,
                                   @Autowired(required = false) CurriculumEvidenceRepository evidenceRepository) {
        this.curriculumLookupService = curriculumLookupService;
        this.confidenceEvaluator = confidenceEvaluator;
        this.evidenceRepository = evidenceRepository;
    }

    @Override
    public ExtractedSubjectDto resolveSubject(ExtractedSubjectDto extracted, ResolutionContext context) {
        if (extracted == null) {
            return null;
        }

        String rawCode = extracted.subjectCode();
        String code = rawCode != null ? rawCode.trim().replaceAll("\\s+", "").toUpperCase(Locale.ROOT) : "";
        String university = context != null ? context.university() : null;
        boolean isExplicitOtherUniv = (university != null && !university.isBlank() && !university.toLowerCase(Locale.ROOT).contains("anna"));
        boolean checkAnnaCurriculum = !isExplicitOtherUniv;
        String regulation = (context != null && context.regulationYear() != null && !context.regulationYear().isBlank())
                ? context.regulationYear().trim() : (checkAnnaCurriculum ? "2021" : null);

        if (code.isEmpty()) {
            if (checkAnnaCurriculum && regulation != null && extracted.subjectName() != null && !extracted.subjectName().isBlank()) {
                Optional<CurriculumLookupService.SubjectInfo> nameMatch = curriculumLookupService.lookupSubjectByName(regulation, extracted.subjectName());
                if (nameMatch.isPresent()) {
                    code = nameMatch.get().subjectCode();
                }
            }
            if (code.isEmpty()) {
                return new ExtractedSubjectDto(
                        "",
                        extracted.subjectName() != null ? extracted.subjectName() : "Unknown Subject",
                        extracted.credits(),
                        cleanGrade(extracted.grade()),
                        BigDecimal.ZERO,
                        true,
                        "Subject code is missing or empty",
                        false,
                        extracted.sourceFileName(),
                        extracted.pageNumber(),
                        CreditSource.UNVERIFIED,
                        null,
                        extracted.status(),
                        extracted.internalMarks(),
                        extracted.externalMarks(),
                        extracted.totalMarks(),
                        extracted.originalSemester(),
                        extracted.isArrear()
                );
            }
        }

        String finalCode = code;
        String finalName = extracted.subjectName();
        BigDecimal finalCredits = extracted.credits();
        CreditSource creditSource = CreditSource.UNVERIFIED;
        // F22: resolution must never silently clear earlier uncertainty.
        boolean needsConfirmation = extracted.needsConfirmation();
        String confirmationReason = extracted.confirmationReason() != null
                ? extracted.confirmationReason().trim() : "";
        if (rawCode == null || rawCode.isBlank()) {
            // Code was suggested from the subject name alone; that is a guess.
            needsConfirmation = true;
            confirmationReason = appendReason(confirmationReason,
                    "Subject code suggested from name ('" + extracted.subjectName() + "' -> " + code + "); please confirm");
        }
        CurriculumEvidenceDto evidence = extracted.evidence();

        // Perform verified curriculum matching when Anna University is active (not explicitly another university)
        if (checkAnnaCurriculum && regulation != null) {
            // 1. Exact Curriculum Lookup
            Optional<CurriculumLookupService.SubjectInfo> exactMatch = curriculumLookupService.lookupSubject(regulation, code);

            if (exactMatch.isPresent()) {
                CurriculumLookupService.SubjectInfo official = exactMatch.get();
                if (namesClearlyMismatch(extracted.subjectName(), official.subjectName())) {
                    needsConfirmation = true;
                    confirmationReason = appendReason(confirmationReason,
                            "Extracted name '" + extracted.subjectName().trim() + "' does not match curriculum name '"
                                    + official.subjectName() + "' for code " + code + "; please confirm");
                }
                finalName = official.subjectName();
                BigDecimal officialCredits = official.defaultCredits();

                if (finalCredits == null) {
                    finalCredits = officialCredits;
                    creditSource = CreditSource.VERIFIED;
                } else {
                    if (finalCredits.compareTo(officialCredits) == 0) {
                        creditSource = CreditSource.VERIFIED;
                    } else {
                        creditSource = CreditSource.EXTRACTED;
                        needsConfirmation = true;
                        confirmationReason = appendReason(confirmationReason, "Extracted credits (" + finalCredits + ") differ from curriculum (differ from official curriculum: " + officialCredits + "); student verification required");
                    }
                }
            } else {
                boolean foundInEvidence = false;
                if (evidenceRepository != null) {
                    String uni = university != null ? university : "Anna University";
                    String dept = (context != null && context.department() != null) ? context.department() : "CSE";
                    Integer sem = context != null ? context.semester() : null;
                    Optional<CurriculumEvidenceDto> pdfEvidence = evidenceRepository.findEvidence(uni, regulation, dept, code, sem);
                    if (pdfEvidence.isPresent()) {
                        CurriculumEvidenceDto ev = pdfEvidence.get();
                        if (ev.subjectName() != null && !ev.subjectName().startsWith("Subject ")) {
                            finalName = ev.subjectName();
                        }
                        if (ev.credits() != null) {
                            BigDecimal officialCredits = ev.credits();
                            if (finalCredits == null) {
                                finalCredits = officialCredits;
                                creditSource = CreditSource.VERIFIED;
                            } else if (finalCredits.compareTo(officialCredits) == 0) {
                                creditSource = CreditSource.VERIFIED;
                            } else {
                                creditSource = CreditSource.EXTRACTED;
                                needsConfirmation = true;
                                confirmationReason = appendReason(confirmationReason, "Extracted credits (" + finalCredits + ") differ from curriculum (differ from official curriculum: " + officialCredits + "); student verification required");
                            }
                        }
                        evidence = ev;
                        foundInEvidence = true;
                    }
                }

                if (!foundInEvidence) {
                    // 2. Fuzzy candidates
                    List<String> candidates = findFuzzyCandidates(code, regulation);

                    if (candidates.size() > 1) {
                        finalCode = code;
                        finalName = (finalName != null && !finalName.isBlank()) ? finalName : "Subject " + code;
                        creditSource = finalCredits != null ? CreditSource.EXTRACTED : CreditSource.UNVERIFIED;
                        needsConfirmation = true;
                        confirmationReason = appendReason(confirmationReason, "Ambiguous subject code; multiple curriculum candidates found. Student verification required");
                    } else if (candidates.size() == 1) {
                        String suggestedCode = candidates.get(0);
                        finalCode = suggestedCode;
                        Optional<CurriculumLookupService.SubjectInfo> suggestedInfo = curriculumLookupService.lookupSubject(regulation, suggestedCode);
                        if (suggestedInfo.isPresent()) {
                            finalName = suggestedInfo.get().subjectName();
                            if (finalCredits == null) {
                                finalCredits = suggestedInfo.get().defaultCredits();
                            }
                        } else if (finalName == null || finalName.isBlank()) {
                            finalName = "Subject " + suggestedCode;
                        }
                        creditSource = CreditSource.UNVERIFIED;
                        needsConfirmation = true;
                        confirmationReason = appendReason(confirmationReason, "Code suggested from OCR text (" + code + " -> " + suggestedCode + "); student confirmation required");
                    } else {
                        finalCode = code;
                        finalName = (finalName != null && !finalName.isBlank()) ? finalName : "Subject " + code;
                        creditSource = CreditSource.UNVERIFIED;
                        needsConfirmation = true;
                        confirmationReason = appendReason(confirmationReason, finalCredits == null
                                ? "Credits not found in curriculum; student verification required"
                                : "Subject code not found in verified curriculum; student verification required");
                    }
                }
            }
        } else {
            // General / other university: preserve extracted observations without assuming Anna University curriculum
            finalCode = code;
            finalName = (finalName != null && !finalName.isBlank()) ? finalName : "Subject " + code;
            creditSource = finalCredits != null ? CreditSource.EXTRACTED : CreditSource.UNVERIFIED;
            needsConfirmation = true;
            confirmationReason = appendReason(confirmationReason, finalCredits == null
                    ? "Credit value required; student confirmation required"
                    : "Extracted from document; student confirmation required");
        }

        // Clean grade and evaluate status
        String grade = cleanGrade(extracted.grade());
        boolean isBacklog = isFailGrade(grade);

        // Confidence evaluation
        ConfidenceEvaluator.EvaluationResult eval = confidenceEvaluator.evaluateSubject(finalCode, grade, finalCredits, regulation);
        BigDecimal confidence = extracted.confidence() != null
                ? extracted.confidence().min(eval.score()) : eval.score();

        if (finalCredits == null) {
            needsConfirmation = true;
            if (confirmationReason.isEmpty()) {
                confirmationReason = "Credits not found in curriculum; student verification required";
            }
        } else if (eval.needsConfirmation()) {
            needsConfirmation = true;
            confirmationReason = appendReason(confirmationReason, eval.reason());
        }

        Integer resolvedSemester = extracted.originalSemester();
        Boolean isArrear = extracted.isArrear();
        if (Boolean.TRUE.equals(isArrear) && resolvedSemester == null && checkAnnaCurriculum && regulation != null) {
            Optional<CurriculumLookupService.SubjectInfo> lookup = curriculumLookupService.lookupSubject(regulation, finalCode);
            if (lookup.isPresent() && lookup.get().semester() != null) {
                resolvedSemester = lookup.get().semester();
            }
        }

        if (checkAnnaCurriculum && evidence == null && evidenceRepository != null && (creditSource == CreditSource.VERIFIED || creditSource == CreditSource.EXTRACTED)) {
            String uni = university != null ? university : "Anna University";
            String dept = context != null && context.department() != null ? context.department() : "CSE";
            Integer sem = (resolvedSemester != null) ? resolvedSemester : (context != null ? context.semester() : null);
            Optional<CurriculumEvidenceDto> found = evidenceRepository.findEvidence(uni, regulation, dept, finalCode, sem);
            if (found.isPresent()) {
                evidence = found.get();
            }
        }

        return new ExtractedSubjectDto(
                finalCode,
                finalName,
                finalCredits,
                grade,
                confidence,
                needsConfirmation,
                confirmationReason,
                isBacklog,
                extracted.sourceFileName(),
                extracted.pageNumber(),
                creditSource,
                evidence,
                extracted.status(),
                extracted.internalMarks(),
                extracted.externalMarks(),
                extracted.totalMarks(),
                resolvedSemester,
                isArrear
        );
    }

    @Override
    public List<ExtractedSubjectDto> resolveSubjects(List<ExtractedSubjectDto> subjects, ResolutionContext context) {
        if (subjects == null) {
            return Collections.emptyList();
        }
        List<ExtractedSubjectDto> resolved = new ArrayList<>(subjects.size());
        for (ExtractedSubjectDto sub : subjects) {
            resolved.add(resolveSubject(sub, context));
        }
        return resolved;
    }

    @Override
    public ExtractedSubjectDto resolveVisionSubject(VisionSubjectObservationDto visionSubject, ResolutionContext context) {
        if (visionSubject == null) {
            return null;
        }

        // Wrap raw vision observation into an intermediate unverified ExtractedSubjectDto
        ExtractedSubjectDto intermediate = new ExtractedSubjectDto(
                visionSubject.rawSubjectCode(),
                visionSubject.rawSubjectName(),
                visionSubject.rawCredits(),
                visionSubject.rawGrade(),
                // Vision rows are unverified observations, not cross-checked facts:
                // low confidence + explicit confirmation until the student verifies.
                BigDecimal.valueOf(0.60),
                true,
                "Vision AI observation; not cross-checked against OCR, please confirm",
                false,
                null,
                null,
                CreditSource.UNVERIFIED,
                null,
                visionSubject.status(),
                visionSubject.internalMarks(),
                visionSubject.externalMarks(),
                visionSubject.totalMarks()
        );

        return resolveSubject(intermediate, context);
    }

    @Override
    public List<ExtractedSubjectDto> resolveVisionObservations(RawVisionObservationDto visionResult, ResolutionContext context) {
        if (visionResult == null || visionResult.subjects() == null) {
            return Collections.emptyList();
        }

        ResolutionContext effectiveContext = context != null ? context : ResolutionContext.of(
                visionResult.detectedUniversity(),
                visionResult.detectedRegulation(),
                visionResult.detectedDepartment(),
                visionResult.detectedSemester()
        );

        List<ExtractedSubjectDto> resolved = new ArrayList<>();
        for (VisionSubjectObservationDto obs : visionResult.subjects()) {
            resolved.add(resolveVisionSubject(obs, effectiveContext));
        }
        return resolved;
    }

    static String appendReason(String existing, String addition) {
        if (addition == null || addition.isBlank()) return existing != null ? existing : "";
        if (existing == null || existing.isBlank()) return addition.trim();
        return existing.contains(addition.trim()) ? existing : existing + "; " + addition.trim();
    }

    /**
     * True only when an extracted name shares no significant word with the
     * curriculum name for the same code -- a sign the code may have been
     * misread as a different valid code (F22). Placeholder/blank names and
     * partial names that overlap the official name do not flag.
     */
    public static boolean namesClearlyMismatch(String extractedName, String officialName) {
        if (extractedName == null || officialName == null) return false;
        String extracted = extractedName.trim();
        if (extracted.isBlank() || extracted.toLowerCase(Locale.ROOT).startsWith("subject ")) return false;
        Set<String> extractedTokens = significantTokens(extracted);
        Set<String> officialTokens = significantTokens(officialName);
        if (extractedTokens.isEmpty() || officialTokens.isEmpty()) return false;
        extractedTokens.retainAll(officialTokens);
        return extractedTokens.isEmpty();
    }

    private static Set<String> significantTokens(String name) {
        Set<String> stop = Set.of("and", "of", "the", "for", "in", "to", "a", "an");
        Set<String> tokens = new HashSet<>();
        for (String tok : name.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) {
            if (tok.length() >= 3 && !stop.contains(tok)) tokens.add(tok);
        }
        return tokens;
    }

    // --- Fuzzy candidate detection ---

    private List<String> findFuzzyCandidates(String code, String regulation) {
        List<String> matches = new ArrayList<>();
        Set<String> allCandidates = new LinkedHashSet<>(Arrays.asList(KNOWN_CURRICULUM_CODES));
        if (curriculumLookupService != null) {
            for (CurriculumLookupService.SubjectInfo info : curriculumLookupService.getAllSubjects(regulation)) {
                allCandidates.add(info.subjectCode());
            }
        }

        String normalizedQuery = normalizeConfusion(code);

        for (String candidate : allCandidates) {
            int maxDist = candidate.length() >= 6 ? 2 : 1;
            int dist = weightedDistance(code, candidate);
            if (dist <= maxDist || normalizeConfusion(candidate).equals(normalizedQuery)) {
                matches.add(candidate);
            }
        }
        return matches;
    }

    private static String normalizeConfusion(String str) {
        return str.replace('5', 'S')
                .replace('0', 'O')
                .replace('1', 'I')
                .replace('8', 'B')
                .replace('G', 'C');
    }

    private static int weightedDistance(String s1, String s2) {
        if (Math.abs(s1.length() - s2.length()) > 2) return 99;
        int d = 0;
        int minLen = Math.min(s1.length(), s2.length());
        for (int i = 0; i < minLen; i++) {
            char c1 = s1.charAt(i);
            char c2 = s2.charAt(i);
            if (c1 != c2) {
                if (isConfusionPair(c1, c2)) {
                    d += 1;
                } else {
                    d += 2;
                }
            }
        }
        d += Math.abs(s1.length() - s2.length()) * 2;
        return d;
    }

    private static boolean isConfusionPair(char a, char b) {
        return (a == 'S' && b == '5') || (a == '5' && b == 'S')
                || (a == 'O' && b == '0') || (a == '0' && b == 'O')
                || (a == 'I' && b == '1') || (a == '1' && b == 'I')
                || (a == 'B' && b == '8') || (a == '8' && b == 'B')
                || (a == 'C' && b == 'G') || (a == 'G' && b == 'C');
    }

    private String cleanGrade(String raw) {
        if (raw == null) return "";
        return raw.trim().toUpperCase(Locale.ROOT);
    }

    private boolean isFailGrade(String grade) {
        if (grade == null) return false;
        String g = grade.trim().toUpperCase(Locale.ROOT);
        return g.equals("RA") || g.equals("U") || g.equals("SA") || g.equals("W") || g.equals("AB")
                || g.equals("F") || g.equals("FAIL") || g.equals("ABSENT");
    }
}
