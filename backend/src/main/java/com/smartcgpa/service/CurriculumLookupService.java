package com.smartcgpa.service;

import java.math.BigDecimal;
import java.util.Optional;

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
    
    Optional<SubjectInfo> lookupSubject(String regulationYear, String subjectCode);
    Optional<SubjectInfo> lookupSubjectByName(String regulationYear, String subjectName);
    java.util.Collection<SubjectInfo> getAllSubjects(String regulationYear);
    boolean isCurriculumSupported(String university, String regulationYear, String department);
}

