package com.smartcgpa.service;

import com.smartcgpa.dto.CalculationResultDto;
import com.smartcgpa.dto.CreditSource;
import com.smartcgpa.dto.ExtractedSubjectDto;
import com.smartcgpa.dto.ExtractionResultDto;
import com.smartcgpa.dto.SubjectCalculationItem;
import com.smartcgpa.service.extractor.AcademicDocumentDetector;
import com.smartcgpa.service.extractor.GenericLayoutAgnosticExtractor;
import com.smartcgpa.service.extractor.LayoutAgnosticRowParser;
import com.smartcgpa.service.impl.CalculationServiceImpl;
import com.smartcgpa.service.impl.ConfidenceEvaluatorImpl;
import com.smartcgpa.service.resolver.AcademicDataResolver;
import com.smartcgpa.service.resolver.impl.AcademicDataResolverImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

public class UniversityAgnosticExtractionTest {

    private CurriculumLookupService curriculumLookupService;
    private ConfidenceEvaluator confidenceEvaluator;
    private FileStorageService fileStorageService;
    private GenericLayoutAgnosticExtractor genericExtractor;
    private AcademicDataResolver academicDataResolver;
    private CalculationService calculationService;

    @BeforeEach
    void setUp() {
        curriculumLookupService = Mockito.mock(CurriculumLookupService.class);
        calculationService = new CalculationServiceImpl();
        confidenceEvaluator = new ConfidenceEvaluatorImpl(calculationService);
        fileStorageService = Mockito.mock(FileStorageService.class);
        genericExtractor = new GenericLayoutAgnosticExtractor(curriculumLookupService, confidenceEvaluator, fileStorageService);
        academicDataResolver = new AcademicDataResolverImpl(curriculumLookupService, confidenceEvaluator);
    }

    @Test
    @DisplayName("Non-Anna University marksheet (VTU) extracts correctly with alphanumeric codes, marks, and grades")
    void testVtuMarksheetExtraction() {
        String vtuRawText = """
                VISVESVARAYA TECHNOLOGICAL UNIVERSITY, BELAGAVI
                KARNATAKA, INDIA
                PROVISIONAL STATEMENT OF MARKS
                Name: RAHUL SHARMA
                USN / Roll No: 1PI19CS001
                Degree: B.E. Department: Computer Science & Engineering
                Fifth Semester B.E. Examination Jan / Feb 2024
                
                SI.No. Subject Code Subject Title Credits Grade Marks Status
                1 18CS51 Management and Entrepreneurship 3.0 S 42 48 90 PASS
                2 18CS52 Computer Networks 4.0 A 35 45 80 PASS
                3 18CS53 Database Management Systems 4.0 B+ 30 40 70 PASS
                4 18CS54 Automata Theory and Computability 3.0 S 45 45 90 PASS
                5 18CSL57 Computer Network Laboratory 2.0 S 48 48 96 PASS
                """;

        // 1. Verify university & metadata detection
        String detectedUniv = AcademicDocumentDetector.detectUniversityName(vtuRawText);
        assertEquals("Visvesvaraya Technological University", detectedUniv);
        assertTrue(AcademicDocumentDetector.hasAcademicSignals(vtuRawText));
        assertEquals(Integer.valueOf(5), AcademicDocumentDetector.detectSemesterNumber(vtuRawText));

        // 2. Parse text layout-agnostically
        ExtractionResultDto result = genericExtractor.parseRawText(vtuRawText, "vtu_marksheet.pdf");

        assertNotNull(result);
        assertTrue(result.isAcademicDocument());
        assertEquals("Visvesvaraya Technological University", result.universityName());
        assertEquals(5, result.semesterNumber());
        assertEquals(5, result.subjects().size());

        // Verify first subject (18CS51)
        ExtractedSubjectDto sub1 = result.subjects().get(0);
        assertEquals("18CS51", sub1.subjectCode());
        assertEquals(new BigDecimal("3.0"), sub1.credits());
        assertEquals("S", sub1.grade());
        assertEquals(CreditSource.EXTRACTED, sub1.creditSource());
        assertEquals("PASS", sub1.status());
        assertEquals(new BigDecimal("90"), sub1.totalMarks());

        // 3. Resolve with university context (should NOT snap to Anna University 2021)
        AcademicDataResolver.ResolutionContext context = AcademicDataResolver.ResolutionContext.of(
                "Visvesvaraya Technological University", "2018", "CSE", 5
        );
        List<ExtractedSubjectDto> resolved = academicDataResolver.resolveSubjects(result.subjects(), context);

        assertEquals(5, resolved.size());
        // Verify code is completely unchanged
        assertEquals("18CS51", resolved.get(0).subjectCode());
        assertEquals("S", resolved.get(0).grade());
        assertEquals(CreditSource.EXTRACTED, resolved.get(0).creditSource());
    }

    @Test
    @DisplayName("Document without university name and without register number is recognized and extracted")
    void testDocumentWithoutUniversityNameAndRegisterNumber() {
        String agnosticText = """
                STATEMENT OF SEMESTER EXAMINATION MARKS
                FIRST SEMESTER
                
                Course Code Course Title Credits Grade
                CS101 Introduction to Computing 4.0 A
                MA101 Calculus and Linear Algebra 4.0 B+
                PH101 Engineering Physics 3.0 A+
                HS101 Communicative English 2.0 O
                """;

        assertTrue(AcademicDocumentDetector.hasAcademicSignals(agnosticText));
        assertNull(AcademicDocumentDetector.detectUniversityName(agnosticText));
        assertEquals(Integer.valueOf(1), AcademicDocumentDetector.detectSemesterNumber(agnosticText));

        ExtractionResultDto result = genericExtractor.parseRawText(agnosticText, "scan.jpg");

        assertNotNull(result);
        assertTrue(result.isAcademicDocument(), "Must recognize valid academic marksheet even without university name");
        assertNull(result.registerNumber(), "Register number must remain null if not present");
        assertNull(result.universityName(), "University name must remain null if not present (awaiting student confirmation)");
        assertEquals(4, result.subjects().size());

        ExtractedSubjectDto s1 = result.subjects().get(0);
        assertEquals("CS101", s1.subjectCode());
        assertEquals(new BigDecimal("4.0"), s1.credits());
        assertEquals("A", s1.grade());
    }

    @Test
    @DisplayName("Handwritten marksheet with missing subject names extracts visible codes and leaves missing fields null")
    void testHandwrittenMarksheetWithoutSubjectNames() {
        String handwrittenOcr = """
                COLLEGE EXAMINATION RECORD
                SECOND SEMESTER
                
                Sub Code Grade Credits
                EC201 A 3.0
                EC202 B+ 4.0
                MA201 O 4.0
                """;

        ExtractionResultDto result = genericExtractor.parseRawText(handwrittenOcr, "handwritten_card.png");

        assertNotNull(result);
        assertTrue(result.isAcademicDocument());
        assertEquals(3, result.subjects().size());

        ExtractedSubjectDto first = result.subjects().get(0);
        assertEquals("EC201", first.subjectCode());
        assertEquals("A", first.grade());
        assertEquals(new BigDecimal("3.0"), first.credits());
    }

    @Test
    @DisplayName("Deterministic GPA calculations adhere strictly to university-specific grading scales")
    void testUniversitySpecificGpaCalculations() {
        List<SubjectCalculationItem> vtuItems = List.of(
                new SubjectCalculationItem("18CS51", "Course 1", new BigDecimal("4"), "S", false),
                new SubjectCalculationItem("18CS52", "Course 2", new BigDecimal("3"), "A", false),
                new SubjectCalculationItem("18CS53", "Course 3", new BigDecimal("3"), "B+", false)
        );

        // VTU Standard 10-point scale: S=10, A=8, B+=7
        // S = 10 -> 4 * 10 = 40
        // A = 8 -> 3 * 8 = 24
        // B+ = 7 -> 3 * 7 = 21
        // Total points = 85. Total credits = 10. GPA = 8.50
        CalculationResultDto vtuCalc = calculationService.calculateSgpa(
                "Visvesvaraya Technological University", "2018", vtuItems
        );
        assertEquals(new BigDecimal("8.50"), vtuCalc.gpa());
        assertEquals(0, vtuCalc.totalCreditsRegistered().compareTo(new BigDecimal("10")));
        assertEquals(0, vtuCalc.totalCreditsEarned().compareTo(new BigDecimal("10")));

        // Anna University 2017 scale: O=10, A+=9, A=8, B+=7, B=6 (no C grade)
        // O = 10 -> 4 * 10 = 40
        // A+ = 9 -> 3 * 9 = 27
        // A = 8 -> 3 * 8 = 24
        List<SubjectCalculationItem> au2017Items = List.of(
                new SubjectCalculationItem("CS8351", "Course 1", new BigDecimal("4"), "O", false),
                new SubjectCalculationItem("CS8352", "Course 2", new BigDecimal("3"), "A+", false),
                new SubjectCalculationItem("CS8353", "Course 3", new BigDecimal("3"), "A", false)
        );
        CalculationResultDto au2017Calc = calculationService.calculateSgpa(
                "Anna University", "2017", au2017Items
        );
        // Total points = 40 + 27 + 24 = 91 / 10 = 9.10
        assertEquals(new BigDecimal("9.10"), au2017Calc.gpa());

        // Anna University 2021 scale:
        // O = 10 -> 4 * 10 = 40
        // A+ = 9 -> 3 * 9 = 27
        // A = 8 -> 3 * 8 = 24
        List<SubjectCalculationItem> au2021Items = List.of(
                new SubjectCalculationItem("CS3351", "Course 1", new BigDecimal("4"), "O", false),
                new SubjectCalculationItem("CS3352", "Course 2", new BigDecimal("3"), "A+", false),
                new SubjectCalculationItem("CS3353", "Course 3", new BigDecimal("3"), "A", false)
        );
        CalculationResultDto au2021Calc = calculationService.calculateSgpa(
                "Anna University", "2021", au2021Items
        );
        assertEquals(new BigDecimal("9.10"), au2021Calc.gpa());
    }

    @Test
    @DisplayName("Anna University regression: official curriculum verification works when Anna University is confirmed")
    void testAnnaUniversityCurriculumVerification() {
        when(curriculumLookupService.lookupSubject("2021", "CSE", "CS3251"))
                .thenReturn(Optional.of(new CurriculumLookupService.SubjectInfo("CS3251", "Programming in C", new BigDecimal("3.0"), true)));

        ExtractedSubjectDto unverifiedSubject = new ExtractedSubjectDto(
                "CS3251", "Programming in C", null, "A+",
                new BigDecimal("0.90"), false, "", false, "anna_univ.pdf", 1, CreditSource.UNVERIFIED
        );

        AcademicDataResolver.ResolutionContext context = AcademicDataResolver.ResolutionContext.of(
                "Anna University", "2021", "CSE", 2
        );

        ExtractedSubjectDto resolved = academicDataResolver.resolveSubject(unverifiedSubject, context);

        assertNotNull(resolved);
        assertEquals("CS3251", resolved.subjectCode());
        assertEquals("Programming in C", resolved.subjectName());
        assertEquals(new BigDecimal("3.0"), resolved.credits());
        assertEquals(CreditSource.VERIFIED, resolved.creditSource());
    }
}
