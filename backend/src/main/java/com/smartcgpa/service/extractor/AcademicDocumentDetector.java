package com.smartcgpa.service.extractor;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * University-agnostic academic document detector.
 * Validates whether an uploaded document exhibits academic marksheet, grade sheet,
 * transcript, or examination record signals from ANY university or institution.
 */
public class AcademicDocumentDetector {

    private static final String[] ACADEMIC_KEYWORDS = {
            "examination marks", "examination mark", "semester",
            "marksheet", "mark sheet", "grade sheet", "marks card",
            "grade card", "transcript", "statement of marks",
            "statement of grades", "provisional certificate", "provisional result",
            "cumulative grade", "counsellor", "counselor",
            "percentage / gpa", "percentage/gpa", "grade point",
            "controller of examinations", "marks / grade", "marks/grade",
            "marks /erade", "marks/erade", "academic excellence",
            "university examination", "register number", "register no",
            "registration no", "roll number", "roll no", "reg. no",
            "hall ticket", "branch b.e", "branch b.tech", "cgpa", "sgpa",
            "grade point average", "credits earned", "credits registered",
            "internal marks", "external marks", "total marks",
            "anna university", "technological university", "deemed university",
            "college of engineering", "institute of technology"
    };

    // Code pattern matching 2-8 alphanumeric characters (e.g. CS101, 18CS51, CS3351, MA101, EC-301)
    private static final Pattern CODE_IN_TEXT_PATTERN = Pattern.compile("\\b([A-Za-z0-9]{2,5}[-_]?[A-Za-z0-9]{1,5})\\b");
    // Standard grade patterns (O, A+, A, B+, B, C, P, S, D, E, F, U, RA, SA, W, AB)
    private static final Pattern GRADE_IN_TEXT_PATTERN = Pattern.compile("(?:^|\\s)(O|A\\+|A|B\\+|B|C\\+|C|P|S|D|E|F|RA|SA|WD|WC|W|U|AB)(?:$|\\s)", Pattern.CASE_INSENSITIVE);

    private static final Pattern UNIVERSITY_PATTERN = Pattern.compile(
            "(?i)\\b([A-Za-z\\s\\.,&'-]+?(?:University|Vishwavidyalaya|Institute of Technology|Deemed University|Autonomous Institution))\\b"
    );

    private static final Pattern DEGREE_PATTERN = Pattern.compile(
            "(?i)\\b(B\\.?E\\.?|B\\.?Tech\\.?|B\\.?Sc\\.?|B\\.?Com\\.?|B\\.?C\\.?A\\.?|M\\.?E\\.?|M\\.?Tech\\.?|M\\.?B\\.?A\\.?|M\\.?C\\.?A\\.?|M\\.?Sc\\.?|Diploma)\\b"
    );

    private static final Pattern EXAM_PERIOD_PATTERN = Pattern.compile(
            "(?i)(?:Result\\s*for\\s+)?(Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|Jun(?:e)?|Jul(?:y)?|Aug(?:ust)?|Sep(?:tember)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)(?:\\s*[/&\\-]\\s*(Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|Jun(?:e)?|Jul(?:y)?|Aug(?:ust)?|Sep(?:tember)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?))?\\s*(?:Examination[s]?,?\\s*)?([12]\\d{3})"
    );

    private static final Pattern ACADEMIC_YEAR_PATTERN = Pattern.compile(
            "(?i)(?:Academic\\s*Year|Session|Batch)\\s*[:\\-]?\\s*([12]\\d{3}\\s*[-–/]\\s*(?:[12]\\d{3}|\\d{2}))"
    );

    private static final Pattern DEPARTMENT_PATTERN = Pattern.compile(
            "(?i)(?:Branch|Department|Dept\\.?|Programme)\\s*[:\\.]?\\s*([A-Za-z\\s&,\\.\\-]+?)(?:\\r?\\n|Semester|Regulation|Register|Roll|Batch|$)"
    );

    private static final Pattern INSTITUTION_PATTERN = Pattern.compile(
            "(?i)\\b([A-Za-z\\s\\.,&'-]+?(?:College of Engineering|Engineering College|Institute of Engineering|College of Technology|Polytechnic))\\b"
    );

    private static final Pattern REGULATION_PATTERN = Pattern.compile(
            "(?i)(?:Regulations?|Regulation\\s*Year|Reg\\.?)\\s*[:\\-]?\\s*([12]\\d{3})"
    );

    /**
     * Determines whether the supplied text exhibits sufficient academic marksheet signals.
     */
    public static boolean hasAcademicSignals(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        int keywordHits = 0;
        for (String kw : ACADEMIC_KEYWORDS) {
            if (lower.contains(kw)) {
                keywordHits++;
            }
        }
        if (keywordHits >= 1) {
            return true;
        }

        // Check if multiple subject code patterns and grade patterns exist
        Matcher codeMatcher = CODE_IN_TEXT_PATTERN.matcher(text);
        int codeCount = 0;
        while (codeMatcher.find()) {
            codeCount++;
        }

        Matcher gradeMatcher = GRADE_IN_TEXT_PATTERN.matcher(text);
        int gradeCount = 0;
        while (gradeMatcher.find()) {
            gradeCount++;
        }

        return (codeCount >= 2 && gradeCount >= 2);
    }

    /**
     * Extracts university name if recognized or mentioned in document text.
     */
    public static String detectUniversityName(String text) {
        if (text == null || text.isBlank()) return null;
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.contains("anna university")) {
            return "Anna University";
        }
        if (lower.contains("visvesvaraya technological university") || lower.contains(" vtu ") || lower.startsWith("vtu ")) {
            return "Visvesvaraya Technological University";
        }
        if (lower.contains("jawaharlal nehru technological university") || lower.contains(" jntu ") || lower.contains("jntuh") || lower.contains("jntuk")) {
            return "Jawaharlal Nehru Technological University";
        }

        Matcher m = UNIVERSITY_PATTERN.matcher(text);
        while (m.find()) {
            String candidate = m.group(1).trim().replaceAll("\\s+", " ");
            String candidateLower = candidate.toLowerCase(Locale.ROOT);
            if (!candidateLower.contains("examination")
                    && !candidateLower.contains("semester")
                    && !candidateLower.contains("counsell")
                    && !candidateLower.contains("record")
                    && candidate.length() > 5
                    && candidate.length() < 80) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * Extracts institution / college name if present.
     */
    public static String detectInstitutionName(String text) {
        if (text == null || text.isBlank()) return null;
        Matcher m = INSTITUTION_PATTERN.matcher(text);
        if (m.find()) {
            String inst = m.group(1).trim().replaceAll("\\s+", " ");
            if (inst.length() > 5 && inst.length() < 90) {
                return inst;
            }
        }
        return null;
    }

    /**
     * Extracts department / branch if present.
     */
    public static String detectDepartment(String text) {
        if (text == null || text.isBlank()) return null;
        Matcher m = DEPARTMENT_PATTERN.matcher(text);
        if (m.find()) {
            String dept = m.group(1).trim();
            dept = dept.replaceAll("^(B\\.?E\\.?|B\\.?Tech\\.?|B\\.Sc|Degree in)\\s*", "").trim();
            if (dept.length() > 2 && dept.length() < 80 && !dept.toLowerCase(Locale.ROOT).contains("university")) {
                return dept;
            }
        }
        return null;
    }

    /**
     * Extracts degree / programme if present.
     */
    public static String detectDegree(String text) {
        if (text == null || text.isBlank()) return null;
        Matcher m = DEGREE_PATTERN.matcher(text);
        if (m.find()) {
            return m.group(1).toUpperCase(Locale.ROOT);
        }
        return null;
    }

    /**
     * Extracts academic year if present.
     */
    public static String detectAcademicYear(String text) {
        if (text == null || text.isBlank()) return null;
        Matcher m = ACADEMIC_YEAR_PATTERN.matcher(text);
        if (m.find()) {
            return m.group(1).trim();
        }
        return null;
    }

    /**
     * Extracts examination period (e.g. "April / May 2024").
     */
    public static String detectExaminationPeriod(String text) {
        if (text == null || text.isBlank()) return null;
        Matcher m = EXAM_PERIOD_PATTERN.matcher(text);
        if (m.find()) {
            String m1 = m.group(1);
            String m2 = m.group(2);
            String year = m.group(3);
            if (m2 != null) {
                return m1 + " / " + m2 + " " + year;
            } else {
                return m1 + " " + year;
            }
        }
        return null;
    }

    // Longest roman numerals first, with word boundaries, so "VI SEMESTER" cannot
    // collapse to Semester 1 via the substring "I SEMESTER" (F21).
    private static final Pattern ROMAN_BEFORE_SEMESTER = Pattern.compile(
            "(?i)\\b(VIII|VII|VI|IV|V|III|II|I)\\s+SEMESTER\\b");
    private static final Pattern ROMAN_AFTER_SEMESTER = Pattern.compile(
            "(?i)\\bSEMESTER\\s*[:\\-]?\\s*(VIII|VII|VI|IV|V|III|II|I)\\b");
    private static final Pattern WORD_BEFORE_SEMESTER = Pattern.compile(
            "(?i)\\b(FIRST|SECOND|THIRD|FOURTH|FIFTH|SIXTH|SEVENTH|EIGHTH)\\s+SEMESTER\\b");
    private static final Pattern ORDINAL_BEFORE_SEMESTER = Pattern.compile(
            "(?i)\\b([1-8])(?:ST|ND|RD|TH)\\s+SEMESTER\\b");
    private static final Pattern DIGIT_AFTER_SEMESTER = Pattern.compile(
            "(?i)\\bSEMESTER\\s*[:\\-]?\\s*0?([1-8])\\b(?!\\.\\d)");

    private static Integer romanToSemester(String roman) {
        return switch (roman.toUpperCase(Locale.ROOT)) {
            case "I" -> 1; case "II" -> 2; case "III" -> 3; case "IV" -> 4;
            case "V" -> 5; case "VI" -> 6; case "VII" -> 7; case "VIII" -> 8;
            default -> null;
        };
    }

    private static Integer wordToSemester(String word) {
        return switch (word.toUpperCase(Locale.ROOT)) {
            case "FIRST" -> 1; case "SECOND" -> 2; case "THIRD" -> 3; case "FOURTH" -> 4;
            case "FIFTH" -> 5; case "SIXTH" -> 6; case "SEVENTH" -> 7; case "EIGHTH" -> 8;
            default -> null;
        };
    }

    private static Integer semesterInLine(String line) {
        Matcher m = ROMAN_BEFORE_SEMESTER.matcher(line);
        if (m.find()) return romanToSemester(m.group(1));
        m = WORD_BEFORE_SEMESTER.matcher(line);
        if (m.find()) return wordToSemester(m.group(1));
        m = ORDINAL_BEFORE_SEMESTER.matcher(line);
        if (m.find()) return Integer.parseInt(m.group(1));
        m = ROMAN_AFTER_SEMESTER.matcher(line);
        if (m.find()) return romanToSemester(m.group(1));
        m = DIGIT_AFTER_SEMESTER.matcher(line);
        if (m.find()) return Integer.parseInt(m.group(1));
        return null;
    }

    /**
     * Extracts the document's current semester number from roman numerals, words,
     * or digit patterns. An explicit "current semester" heading wins; otherwise the
     * first non-arrear semester mention (the document heading) wins, so a later
     * lower-semester arrear mention cannot override it (F21).
     */
    public static Integer detectSemesterNumber(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        Integer firstHeadingSemester = null;
        for (String line : text.split("\\r?\\n")) {
            String lower = line.toLowerCase(Locale.ROOT);
            boolean arrearContext = lower.contains("arrear") || lower.contains("backlog")
                    || lower.contains("supplementary") || lower.contains("previous semester");
            Integer sem = semesterInLine(line);
            if (sem == null) continue;
            if (lower.contains("current") && !arrearContext) {
                return sem;
            }
            if (!arrearContext && firstHeadingSemester == null) {
                firstHeadingSemester = sem;
            }
        }
        return firstHeadingSemester;
    }

    /**
     * Extracts university regulation year (e.g. 2013, 2017, 2021, 2025).
     */
    public static String detectRegulation(String text) {
        if (text == null || text.isBlank()) return null;
        Matcher m = REGULATION_PATTERN.matcher(text);
        if (m.find()) {
            return m.group(1).trim();
        }
        return null;
    }
}
