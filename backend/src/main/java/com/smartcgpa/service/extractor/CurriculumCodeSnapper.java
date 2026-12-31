package com.smartcgpa.service.extractor;

import com.smartcgpa.service.CurriculumLookupService;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;

public class CurriculumCodeSnapper {

    public record SnappedResult(String originalCode, String resolvedCode, boolean wasSnapped) {}

    /**
     * Snaps an OCR subject code to the curriculum catalog only when exactly one candidate is
     * within edit distance 1 (or 2 for 6+ char codes), treating OCR confusion pairs
     * (S/5, 0/O, 1/I, 8/B, C/G) as distance-0/low-cost substitutions.
     */
    public static SnappedResult snap(String rawCode, CurriculumLookupService lookupService, String regulation, String department) {
        if (rawCode == null) return new SnappedResult("", "", false);
        String code = rawCode.trim().toUpperCase(Locale.ROOT);

        // 1. Direct match check
        if (lookupService.lookupSubject(regulation, department, code).isPresent()) {
            return new SnappedResult(rawCode, code, false);
        }
        // Candidate codes come from the student's own department catalog;
        // the legacy known-code list is CSE-centric and is only used when
        // the department is unknown or CSE, never for another department.
        String dept = CurriculumLookupService.normalizeDepartment(department);
        java.util.List<String> candidates = new java.util.ArrayList<>();
        if (regulation != null) {
            for (CurriculumLookupService.SubjectInfo info
                    : lookupService.getAllSubjects(regulation, department)) {
                candidates.add(info.subjectCode());
            }
        }
        if (dept == null || "CSE".equals(dept)) {
            for (String c : KnownCurriculumCodes.ALL_CODES) {
                if (!candidates.contains(c)) {
                    candidates.add(c);
                }
            }
        }
        for (String c : candidates) {
            if (c.equalsIgnoreCase(code)) {
                return new SnappedResult(rawCode, c, false);
            }
        }

        // Known OCR confusion normalized form
        String normalizedQuery = normalizeConfusion(code);

        // 2. Scan candidates in curriculum
        String matchedCandidate = null;
        int candidateCount = 0;

        // Candidate check across common prefix codes
        // If lookupService has the key or we test standard code variations
        for (String candidate : candidates) {
            int maxDist = candidate.length() >= 6 ? 2 : 1;
            int dist = weightedDistance(code, candidate);
            if (dist <= maxDist || normalizeConfusion(candidate).equals(normalizedQuery)) {
                candidateCount++;
                matchedCandidate = candidate;
            }
        }

        if (candidateCount == 1 && matchedCandidate != null) {
            return new SnappedResult(rawCode, matchedCandidate, true);
        }

        return new SnappedResult(rawCode, code, false);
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

    private static class KnownCurriculumCodes {
        static final String[] ALL_CODES = {
                "HS3152", "MA3151", "PH3151", "CY3151", "GE3151",
                "HS3252", "MA3251", "CS3251", "GE3251", "GE3252",
                "CCS341", "CCS345", "CCS354", "CCS355", "CCS356", "CCW331",
                "IT3681", "CCS372", "CS3691", "MX3089", "OBT351",
                "CS3352", "CB3491", "CS3551",
                "HS8151", "MA8151", "PH8151", "GE8151"
        };
    }
}
