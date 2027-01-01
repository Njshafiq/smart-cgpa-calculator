package com.smartcgpa.service;

import com.smartcgpa.service.impl.CurriculumLookupServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regulation 2017 and 2025 curriculum coverage. Subject details extracted
 * from official Anna University curriculum PDFs (see
 * backend/curriculum-sources/SOURCES.md); full PDFs are not committed.
 */
class AllRegulationsCurriculumTest {

    private CurriculumLookupServiceImpl lookup;

    @BeforeEach
    void setUp() {
        lookup = new CurriculumLookupServiceImpl();
        lookup.init();
    }

    @Test
    void regulation2017CountsPerDepartment() {
        Map<String, Integer> expected = Map.of(
                "CSE", 93, "IT", 93, "ECE", 89, "EEE", 90, "MECH", 83, "CIVIL", 92);
        expected.forEach((dept, count) -> {
            var subjects = lookup.getAllSubjects("2017", dept);
            assertEquals(count, subjects.size(), dept);
            Set<Integer> semesters = subjects.stream()
                    .map(CurriculumLookupService.SubjectInfo::semester)
                    .collect(Collectors.toSet());
            for (int sem = 1; sem <= 8; sem++) {
                assertTrue(semesters.contains(sem), dept + " missing semester " + sem);
            }
        });
        // AIML did not exist under Regulation 2017.
        assertTrue(lookup.getAllSubjects("2017", "AIML").isEmpty());
    }

    @Test
    void regulation2025CountsPerDepartment() {
        // Official R2025 PDFs print subject codes for semesters 1-4 only;
        // semester 5-8 subjects are listed without codes, so only coded
        // subjects are included.
        Map<String, Integer> expected = Map.of(
                "CSE", 33, "IT", 32, "ECE", 35, "EEE", 37,
                "MECH", 35, "CIVIL", 39, "AIML", 33);
        expected.forEach((dept, count) -> {
            var subjects = lookup.getAllSubjects("2025", dept);
            assertEquals(count, subjects.size(), dept);
            Set<Integer> semesters = subjects.stream()
                    .map(CurriculumLookupService.SubjectInfo::semester)
                    .collect(Collectors.toSet());
            assertEquals(Set.of(1, 2, 3, 4), semesters, dept);
        });
    }

    @Test
    void sampleLookupPerRegulationIsCorrect() {
        var r2017 = lookup.lookupSubject("2017", "CSE", "CS8391");
        assertTrue(r2017.isPresent());
        assertEquals("Data Structures", r2017.get().subjectName());
        assertEquals(3, r2017.get().defaultCredits().intValue());

        var r2017Ece = lookup.lookupSubject("2017", "ECE", "EC8352");
        assertTrue(r2017Ece.isPresent());
        assertEquals("Signals and Systems", r2017Ece.get().subjectName());
        assertEquals(4, r2017Ece.get().defaultCredits().intValue());

        var r2025 = lookup.lookupSubject("2025", "CSE", "CS25C08");
        assertTrue(r2025.isPresent());
        assertEquals("Data Structures", r2025.get().subjectName());
        assertEquals(5, r2025.get().defaultCredits().intValue());

        var r2025Eee = lookup.lookupSubject("2025", "EEE", "EE25401");
        assertTrue(r2025Eee.isPresent());
        assertEquals("Transmission and Distribution", r2025Eee.get().subjectName());
    }

    @Test
    void wrongRegulationLookupReturnsNothing() {
        // CS8391 is a Regulation 2017 code; it must not resolve under 2021/2025.
        assertTrue(lookup.lookupSubject("2021", "CSE", "CS8391").isEmpty());
        assertTrue(lookup.lookupSubject("2025", "CSE", "CS8391").isEmpty());
        // CS25C08 is a Regulation 2025 code; it must not resolve under 2017/2021.
        assertTrue(lookup.lookupSubject("2017", "CSE", "CS25C08").isEmpty());
        assertTrue(lookup.lookupSubject("2021", "CSE", "CS25C08").isEmpty());
        // CS3251 is a Regulation 2021 code; it must not resolve under 2017/2025.
        assertTrue(lookup.lookupSubject("2017", "CSE", "CS3251").isEmpty());
        assertTrue(lookup.lookupSubject("2025", "CSE", "CS3251").isEmpty());
    }

    @Test
    void supportedRegulations() {
        assertTrue(lookup.isCurriculumSupported("Anna University", "2017", "Civil Engineering"));
        assertFalse(lookup.isCurriculumSupported("Anna University", "2017", "AIML"));
        assertTrue(lookup.isCurriculumSupported("Anna University", "2025", "AIML"));
        assertTrue(lookup.isCurriculumSupported("Anna University", "2025", "ECE"));
        assertFalse(lookup.isCurriculumSupported("Anna University", "2013", "CSE"));
    }
}
