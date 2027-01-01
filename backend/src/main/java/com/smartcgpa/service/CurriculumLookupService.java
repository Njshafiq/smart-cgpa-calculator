package com.smartcgpa.service;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

public interface CurriculumLookupService {
    record SubjectInfo(
            String subjectCode,
            String subjectName,
            BigDecimal defaultCredits,
            boolean isVerified,
            String category,
            Integer semester,
            String department
    ) {
        // Backward-compatible 4-arg constructor
        public SubjectInfo(String subjectCode, String subjectName, BigDecimal defaultCredits, boolean isVerified) {
            this(subjectCode, subjectName, defaultCredits, isVerified, null, null, null);
        }
    }

    /** Departments with official Regulation 2021 curriculum data in the app. */
    Set<String> SUPPORTED_DEPARTMENTS = Set.of("CSE", "IT", "ECE", "EEE", "MECH", "CIVIL", "AIML");

    /**
     * Normalizes a department name or code to the canonical code used in
     * curriculumData.json (CSE, IT, ECE, EEE, MECH, CIVIL, AIML).
     * Returns null for an unknown/blank department: callers must then apply
     * no department-specific correction rather than guessing CSE.
     */
    static String normalizeDepartment(String department) {
        if (department == null || department.isBlank()) {
            return null;
        }
        String d = department.toUpperCase(Locale.ROOT).replaceAll("[^A-Z]", "");
        if (d.isEmpty()) {
            return null;
        }
        // AIML before CSE: "CSE (Artificial Intelligence and Machine Learning)"
        if (d.equals("AIML") || d.contains("ARTIFICIALINTELLIGENCEANDMACHINELEARNING")
                || d.contains("CSEAIML") || d.endsWith("AIML")) {
            return "AIML";
        }
        if (d.equals("ECE") || d.contains("ELECTRONICSANDCOMMUNICATION")) {
            return "ECE";
        }
        if (d.equals("EEE") || d.contains("ELECTRICALANDELECTRONICS")) {
            return "EEE";
        }
        if (d.equals("IT") || d.contains("INFORMATIONTECHNOLOGY")) {
            return "IT";
        }
        if (d.equals("MECH") || d.contains("MECHANICAL")) {
            return "MECH";
        }
        if (d.equals("CIVIL") || d.contains("CIVILENGINEERING")) {
            return "CIVIL";
        }
        if (d.equals("CSE") || d.contains("COMPUTERSCIENCE")) {
            return "CSE";
        }
        return null;
    }

    /**
     * Department-aware lookup. A known department matches only that
     * department's curriculum. An unknown department matches only when every
     * department agrees on the subject name and credits for the code (a
     * common subject), so no wrong-department correction is ever applied.
     */
    Optional<SubjectInfo> lookupSubject(String regulationYear, String department, String subjectCode);

    Optional<SubjectInfo> lookupSubjectByName(String regulationYear, String department, String subjectName);

    java.util.Collection<SubjectInfo> getAllSubjects(String regulationYear, String department);

    /** Legacy department-agnostic lookup; same safety rule as unknown department. */
    default Optional<SubjectInfo> lookupSubject(String regulationYear, String subjectCode) {
        return lookupSubject(regulationYear, null, subjectCode);
    }

    default Optional<SubjectInfo> lookupSubjectByName(String regulationYear, String subjectName) {
        return lookupSubjectByName(regulationYear, null, subjectName);
    }

    default java.util.Collection<SubjectInfo> getAllSubjects(String regulationYear) {
        return getAllSubjects(regulationYear, null);
    }

    boolean isCurriculumSupported(String university, String regulationYear, String department);
}
