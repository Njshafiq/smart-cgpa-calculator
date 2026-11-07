package com.smartcgpa.service.resolver;

import com.smartcgpa.dto.CreditSource;
import com.smartcgpa.dto.ExtractedSubjectDto;
import com.smartcgpa.dto.RawVisionObservationDto;
import com.smartcgpa.dto.VisionSubjectObservationDto;
import com.smartcgpa.service.CalculationService;
import com.smartcgpa.service.ConfidenceEvaluator;
import com.smartcgpa.service.CurriculumLookupService;
import com.smartcgpa.service.impl.CalculationServiceImpl;
import com.smartcgpa.service.impl.ConfidenceEvaluatorImpl;
import com.smartcgpa.service.impl.CurriculumLookupServiceImpl;
import com.smartcgpa.service.resolver.impl.AcademicDataResolverImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Rigorous unit tests for AcademicDataResolverImpl.
 * Validates exact matching, zero credits, conflicting credits, unknown codes,
 * ambiguous codes, multi-regulation lookups, and unverified vision observation handling.
 */
class AcademicDataResolverTest {

    private AcademicDataResolver resolver;
    private CurriculumLookupService lookupService;
    private ConfidenceEvaluator confidenceEvaluator;

    @BeforeEach
    void setUp() {
        CurriculumLookupServiceImpl impl = new CurriculumLookupServiceImpl();
        impl.init();
        this.lookupService = impl;

        CalculationService calcService = new CalculationServiceImpl();
        this.confidenceEvaluator = new ConfidenceEvaluatorImpl(calcService);

        this.resolver = new AcademicDataResolverImpl(lookupService, confidenceEvaluator);
    }

    // 1. Exact Curriculum Matching Tests

    @Test
    @DisplayName("Exact code matching retrieves verified name and credits from curriculum")
    void exactMatchingRetrievesVerifiedNameAndCredits() {
        ExtractedSubjectDto raw = new ExtractedSubjectDto(
                "MA3151", "Matrices and Calculus", null, "A+", BigDecimal.valueOf(0.95),
                false, "", false, "marksheet.pdf", 1, CreditSource.UNVERIFIED, null
        );

        ExtractedSubjectDto resolved = resolver.resolveSubject(raw, AcademicDataResolver.ResolutionContext.of("2021"));

        assertNotNull(resolved);
        assertEquals("MA3151", resolved.subjectCode());
        assertEquals("Matrices and Calculus", resolved.subjectName());
        assertEquals(0, new BigDecimal("4.0").compareTo(resolved.credits()));
        assertEquals(CreditSource.VERIFIED, resolved.creditSource());
        assertFalse(resolved.needsConfirmation());
    }

    @Test
    @DisplayName("MX3089 is strictly resolved to 0.0 credits, Category MC, with VERIFIED credit source")
    void mx3089IsStrictlyZeroCreditsAndVerified() {
        ExtractedSubjectDto raw = new ExtractedSubjectDto(
                "MX3089", null, null, "Pass", BigDecimal.valueOf(0.90),
                false, "", false, null, null, CreditSource.UNVERIFIED, null
        );

        ExtractedSubjectDto resolved = resolver.resolveSubject(raw, AcademicDataResolver.ResolutionContext.of("2021"));

        assertEquals("MX3089", resolved.subjectCode());
        assertEquals("Industrial Safety", resolved.subjectName());
        assertNotNull(resolved.credits());
        assertEquals(0, BigDecimal.ZERO.compareTo(resolved.credits()));
        assertEquals(CreditSource.VERIFIED, resolved.creditSource());
    }

    @Test
    @DisplayName("OBT351 is resolved to 3.0 credits, Category OEC, with VERIFIED credit source")
    void obt351IsThreeCreditsAndVerified() {
        ExtractedSubjectDto raw = new ExtractedSubjectDto(
                "OBT351", null, null, "A", BigDecimal.valueOf(0.90),
                false, "", false, null, null, CreditSource.UNVERIFIED, null
        );

        ExtractedSubjectDto resolved = resolver.resolveSubject(raw, AcademicDataResolver.ResolutionContext.of("2021"));

        assertEquals("OBT351", resolved.subjectCode());
        assertEquals("Food, Nutrition and Health", resolved.subjectName());
        assertEquals(0, new BigDecimal("3.0").compareTo(resolved.credits()));
        assertEquals(CreditSource.VERIFIED, resolved.creditSource());
    }

    // 2. Explicit Zero Credits Preservation

    @Test
    @DisplayName("Explicit extracted zero credits for MX3089 is preserved without discrepancy")
    void explicitZeroCreditsIsPreserved() {
        ExtractedSubjectDto raw = new ExtractedSubjectDto(
                "MX3089", "Industrial Safety", BigDecimal.ZERO, "A+", BigDecimal.valueOf(0.95),
                false, "", false, "marksheet.pdf", 1, CreditSource.EXTRACTED, null
        );

        ExtractedSubjectDto resolved = resolver.resolveSubject(raw, AcademicDataResolver.ResolutionContext.of("2021"));

        assertEquals(0, BigDecimal.ZERO.compareTo(resolved.credits()));
        assertEquals(CreditSource.VERIFIED, resolved.creditSource());
        assertFalse(resolved.needsConfirmation());
    }

    // 3. Conflicting Credits Tests

    @Test
    @DisplayName("Conflicting credits flags discrepancy and preserves original extracted credit value")
    void conflictingCreditsFlagsDiscrepancyAndPreservesOriginal() {
        // MX3089 is officially 0.0 credits, but document extracted 3.0 credits
        ExtractedSubjectDto raw = new ExtractedSubjectDto(
                "MX3089", "Industrial Safety", new BigDecimal("3.0"), "A+", BigDecimal.valueOf(0.95),
                false, "", false, "marksheet.pdf", 1, CreditSource.EXTRACTED, null
        );

        ExtractedSubjectDto resolved = resolver.resolveSubject(raw, AcademicDataResolver.ResolutionContext.of("2021"));

        // Must PRESERVE extracted value: 3.0
        assertEquals(0, new BigDecimal("3.0").compareTo(resolved.credits()));
        assertEquals(CreditSource.EXTRACTED, resolved.creditSource());
        assertTrue(resolved.needsConfirmation());
        assertTrue(resolved.confirmationReason().contains("differ from official curriculum"));
    }

    @Test
    @DisplayName("Conflicting credits for standard 3-credit course extracted as 4 credits flags discrepancy")
    void conflictingCreditsForStandardCourseFlagsDiscrepancy() {
        // CS3251 is officially 3.0 credits, but document extracted 4.0
        ExtractedSubjectDto raw = new ExtractedSubjectDto(
                "CS3251", "Programming in C", new BigDecimal("4.0"), "B+", BigDecimal.valueOf(0.95),
                false, "", false, "marksheet.pdf", 1, CreditSource.EXTRACTED, null
        );

        ExtractedSubjectDto resolved = resolver.resolveSubject(raw, AcademicDataResolver.ResolutionContext.of("2021"));

        assertEquals(0, new BigDecimal("4.0").compareTo(resolved.credits()));
        assertEquals(CreditSource.EXTRACTED, resolved.creditSource());
        assertTrue(resolved.needsConfirmation());
        assertTrue(resolved.confirmationReason().contains("differ from official curriculum"));
    }

    // 4. Unknown Code Handling

    @Test
    @DisplayName("Unknown code with missing credits remains null credits and UNVERIFIED")
    void unknownCodeWithMissingCreditsRemainsNullAndUnverified() {
        ExtractedSubjectDto raw = new ExtractedSubjectDto(
                "XX9999", "Special Topics", null, "A", BigDecimal.valueOf(0.80),
                false, "", false, "marksheet.pdf", 1, CreditSource.UNVERIFIED, null
        );

        ExtractedSubjectDto resolved = resolver.resolveSubject(raw, AcademicDataResolver.ResolutionContext.of("2021"));

        assertEquals("XX9999", resolved.subjectCode());
        assertNull(resolved.credits(), "Missing credits for unknown code must remain null");
        assertEquals(CreditSource.UNVERIFIED, resolved.creditSource());
        assertTrue(resolved.needsConfirmation());
        assertTrue(resolved.confirmationReason().contains("Credits not found in curriculum"));
    }

    @Test
    @DisplayName("Unknown code with explicit extracted credits preserves value but remains UNVERIFIED")
    void unknownCodeWithExplicitCreditsPreservesCreditsAndRemainsUnverified() {
        ExtractedSubjectDto raw = new ExtractedSubjectDto(
                "XX9999", "Special Topics", new BigDecimal("3.0"), "A", BigDecimal.valueOf(0.80),
                false, "", false, "marksheet.pdf", 1, CreditSource.EXTRACTED, null
        );

        ExtractedSubjectDto resolved = resolver.resolveSubject(raw, AcademicDataResolver.ResolutionContext.of("2021"));

        assertEquals(0, new BigDecimal("3.0").compareTo(resolved.credits()));
        assertEquals(CreditSource.UNVERIFIED, resolved.creditSource());
        assertTrue(resolved.needsConfirmation());
        assertTrue(resolved.confirmationReason().contains("Subject code not found in verified curriculum"));
    }

    // 5. Multi-Regulation Support

    @Test
    @DisplayName("Different regulations resolve subject codes according to the specified regulation")
    void differentRegulationsResolveCorrectCurriculum() {
        // HS8151 belongs to R2017 with 4.0 credits
        ExtractedSubjectDto r2017Raw = new ExtractedSubjectDto(
                "HS8151", null, null, "O", BigDecimal.valueOf(0.95),
                false, "", false, null, null, CreditSource.UNVERIFIED, null
        );

        ExtractedSubjectDto r2017Resolved = resolver.resolveSubject(r2017Raw, AcademicDataResolver.ResolutionContext.of("2017"));
        assertEquals("HS8151", r2017Resolved.subjectCode());
        assertEquals("Communicative English", r2017Resolved.subjectName());
        assertEquals(0, new BigDecimal("4.0").compareTo(r2017Resolved.credits()));
        assertEquals(CreditSource.VERIFIED, r2017Resolved.creditSource());

        // HS3152 belongs to R2021 with 3.0 credits
        ExtractedSubjectDto r2021Raw = new ExtractedSubjectDto(
                "HS3152", null, null, "O", BigDecimal.valueOf(0.95),
                false, "", false, null, null, CreditSource.UNVERIFIED, null
        );

        ExtractedSubjectDto r2021Resolved = resolver.resolveSubject(r2021Raw, AcademicDataResolver.ResolutionContext.of("2021"));
        assertEquals("HS3152", r2021Resolved.subjectCode());
        assertEquals("Professional English - I", r2021Resolved.subjectName());
        assertEquals(0, new BigDecimal("3.0").compareTo(r2021Resolved.credits()));
        assertEquals(CreditSource.VERIFIED, r2021Resolved.creditSource());
    }

    // 6. Fuzzy Snapping & Ambiguous Code Handling

    @Test
    @DisplayName("Single-candidate OCR typo suggests snapped code but requires confirmation")
    void singleCandidateSuggestsSnappedCodeWithConfirmation() {
        // CS325I is an OCR typo for CS3251 (I -> 1)
        ExtractedSubjectDto raw = new ExtractedSubjectDto(
                "CS325I", null, null, "A", BigDecimal.valueOf(0.80),
                false, "", false, null, null, CreditSource.UNVERIFIED, null
        );

        ExtractedSubjectDto resolved = resolver.resolveSubject(raw, AcademicDataResolver.ResolutionContext.of("2021"));

        assertEquals("CS3251", resolved.subjectCode());
        assertEquals(CreditSource.UNVERIFIED, resolved.creditSource());
        assertTrue(resolved.needsConfirmation());
        assertTrue(resolved.confirmationReason().contains("Code suggested from OCR text"));
    }

    // 7. Vision AI Observation Resolution

    @Test
    @DisplayName("Gemini vision observation matching curriculum is resolved with verified status")
    void visionObservationMatchingCurriculumIsResolved() {
        VisionSubjectObservationDto obs = new VisionSubjectObservationDto(
                "MX3089", "Industrial Safety", new BigDecimal("0"), "A+", "PASS"
        );

        ExtractedSubjectDto resolved = resolver.resolveVisionSubject(obs, AcademicDataResolver.ResolutionContext.of("2021"));

        assertEquals("MX3089", resolved.subjectCode());
        assertEquals("Industrial Safety", resolved.subjectName());
        assertEquals(0, BigDecimal.ZERO.compareTo(resolved.credits()));
        assertEquals(CreditSource.VERIFIED, resolved.creditSource());
        assertEquals("A+", resolved.grade());
    }

    @Test
    @DisplayName("Gemini vision observation with unknown code remains strictly UNVERIFIED")
    void visionObservationWithUnknownCodeRemainsUnverified() {
        VisionSubjectObservationDto obs = new VisionSubjectObservationDto(
                "AI9999", "Deep Learning Laboratory", new BigDecimal("2.0"), "O", "PASS"
        );

        ExtractedSubjectDto resolved = resolver.resolveVisionSubject(obs, AcademicDataResolver.ResolutionContext.of("2021"));

        assertEquals("AI9999", resolved.subjectCode());
        assertEquals(CreditSource.UNVERIFIED, resolved.creditSource());
        assertTrue(resolved.needsConfirmation());
        assertTrue(resolved.confirmationReason().contains("Subject code not found in verified curriculum"));
    }

    @Test
    @DisplayName("RawVisionObservationDto is resolved into list of standardized ExtractedSubjectDtos")
    void rawVisionObservationDtoBatchResolution() {
        RawVisionObservationDto raw = new RawVisionObservationDto(
                "Anna University", "CEG", "CSE", "2021", 6,
                "311521104001", "Student",
                List.of(
                        new VisionSubjectObservationDto("MX3089", "Industrial Safety", null, "A+", "PASS"),
                        new VisionSubjectObservationDto("OBT351", "Food Nutrition", null, "O", "PASS")
                ),
                "gemini-vision", true, null
        );

        List<ExtractedSubjectDto> list = resolver.resolveVisionObservations(raw, null);

        assertEquals(2, list.size());
        assertEquals("MX3089", list.get(0).subjectCode());
        assertEquals(0, BigDecimal.ZERO.compareTo(list.get(0).credits()));
        assertEquals(CreditSource.VERIFIED, list.get(0).creditSource());

        assertEquals("OBT351", list.get(1).subjectCode());
        assertEquals(0, new BigDecimal("3.0").compareTo(list.get(1).credits()));
        assertEquals(CreditSource.VERIFIED, list.get(1).creditSource());
    }
}

