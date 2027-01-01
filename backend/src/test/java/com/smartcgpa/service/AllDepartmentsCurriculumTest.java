package com.smartcgpa.service;

import com.smartcgpa.service.impl.CurriculumLookupServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regulation 2021 curriculum coverage for every claimed department.
 * Data extracted from official Anna University PDFs (see
 * backend/curriculum-sources/SOURCES.md).
 */
class AllDepartmentsCurriculumTest {

    private CurriculumLookupServiceImpl lookup;

    @BeforeEach
    void setUp() {
        lookup = new CurriculumLookupServiceImpl();
        lookup.init();
    }

    @Test
    void everyClaimedDepartmentHasSubjectsInSemesters1To8() {
        for (String dept : CurriculumLookupService.SUPPORTED_DEPARTMENTS) {
            var subjects = lookup.getAllSubjects("2021", dept);
            assertFalse(subjects.isEmpty(), dept + " has no R2021 subjects");
            Set<Integer> semesters = subjects.stream()
                    .map(CurriculumLookupService.SubjectInfo::semester)
                    .collect(Collectors.toSet());
            for (int sem = 1; sem <= 8; sem++) {
                assertTrue(semesters.contains(sem), dept + " missing semester " + sem);
            }
            assertTrue(subjects.stream().allMatch(s -> dept.equals(s.department())),
                    dept + " lookup leaked another department");
        }
    }

    @Test
    void sampleLookupPerDepartmentIsCorrect() {
        Map<String, String[]> samples = Map.of(
                "CSE", new String[]{"CS3251", "Programming in C"},
                "IT", new String[]{"CS3251", "Programming in C"},
                "ECE", new String[]{"EC3551", "Transmission lines and RF Systems"},
                "EEE", new String[]{"EE3251", "Electric Circuit Analysis"},
                "MECH", new String[]{"ME3382", "Drawing Manufacturing Technology Laboratory"},
                "CIVIL", new String[]{"CE3301", "Fluid Mechanics"},
                "AIML", new String[]{"AL3501", "Natural Language Processing"}
        );
        samples.forEach((dept, codeAndName) -> {
            var info = lookup.lookupSubject("2021", dept, codeAndName[0]);
            assertTrue(info.isPresent(), dept + " " + codeAndName[0] + " not found");
            assertEquals(codeAndName[1], info.get().subjectName(), dept);
            assertTrue(info.get().defaultCredits().signum() > 0, dept);
        });
    }

    @Test
    void wrongDepartmentLookupReturnsNothing() {
        // EC3551 exists only in ECE; asking as MECH/CSE must not correct to it.
        assertTrue(lookup.lookupSubject("2021", "MECH", "EC3551").isEmpty());
        assertTrue(lookup.lookupSubject("2021", "CSE", "EC3551").isEmpty());
        assertTrue(lookup.lookupSubject("2021", "ECE", "AL3501").isEmpty());
    }

    @Test
    void fullDepartmentNamesNormalize() {
        assertEquals("CSE", CurriculumLookupService.normalizeDepartment("Computer Science and Engineering"));
        assertEquals("IT", CurriculumLookupService.normalizeDepartment("Information Technology"));
        assertEquals("ECE", CurriculumLookupService.normalizeDepartment("Electronics and Communication Engineering"));
        assertEquals("EEE", CurriculumLookupService.normalizeDepartment("Electrical and Electronics Engineering"));
        assertEquals("MECH", CurriculumLookupService.normalizeDepartment("Mechanical Engineering"));
        assertEquals("CIVIL", CurriculumLookupService.normalizeDepartment("Civil Engineering"));
        assertEquals("AIML", CurriculumLookupService.normalizeDepartment(
                "Computer Science and Engineering (Artificial Intelligence and Machine Learning)"));
        assertNull(CurriculumLookupService.normalizeDepartment("Aeronautical Engineering"));
        assertNull(CurriculumLookupService.normalizeDepartment(""));
        assertNull(CurriculumLookupService.normalizeDepartment(null));

        var info = lookup.lookupSubject("2021", "Electronics and Communication Engineering", "EC3551");
        assertTrue(info.isPresent());
    }

    @Test
    void unknownDepartmentAndRegulationGetNoCorrection() {
        assertTrue(lookup.getAllSubjects("2021", "Aeronautical Engineering").isEmpty());
        assertTrue(lookup.lookupSubject(null, "ECE", "EC3551").isEmpty());
        assertFalse(lookup.isCurriculumSupported("Anna University", "2021", "Aeronautical Engineering"));
        assertTrue(lookup.isCurriculumSupported("Anna University", "2021", "Mechanical Engineering"));
        assertTrue(lookup.isCurriculumSupported("Anna University", "2017", "ECE"));
        assertFalse(lookup.isCurriculumSupported("Anna University", "2017", "AIML"));
    }
}
