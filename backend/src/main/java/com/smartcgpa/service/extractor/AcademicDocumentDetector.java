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
    private static final Pattern GRADE_IN_TEXT_PATTERN = Pattern.compile("(?:^|\\s)(O|A\\+|A|B\\+|B|C|P|S|D|E|F|RA|SA|W|U|AB)(?:$|\\s)", Pattern.CASE_INSENSITIVE);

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

    /**
     * Extracts semester number from roman numerals, words, or standard digit patterns.
     */
    public static Integer detectSemesterNumber(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String upper = text.toUpperCase(Locale.ROOT);
        if (upper.contains("FIRST SEMESTER") || upper.contains("1ST SEMESTER") || upper.contains("I SEMESTER") || upper.contains("SEMESTER 1") || upper.contains("SEMESTER: 1") || upper.contains("SEMESTER - 1")) return 1;
        if (upper.contains("SECOND SEMESTER") || upper.contains("2ND SEMESTER") || upper.contains("II SEMESTER") || upper.contains("SEMESTER 2") || upper.contains("SEMESTER: 2") || upper.contains("SEMESTER - 2")) return 2;
        if (upper.contains("THIRD SEMESTER") || upper.contains("3RD SEMESTER") || upper.contains("III SEMESTER") || upper.contains("SEMESTER 3") || upper.contains("SEMESTER: 3") || upper.contains("SEMESTER - 3")) return 3;
        if (upper.contains("FOURTH SEMESTER") || upper.contains("4TH SEMESTER") || upper.contains("IV SEMESTER") || upper.contains("SEMESTER 4") || upper.contains("SEMESTER: 4") || upper.contains("SEMESTER - 4")) return 4;
        if (upper.contains("FIFTH SEMESTER") || upper.contains("5TH SEMESTER") || upper.contains("V SEMESTER") || upper.contains("SEMESTER 5") || upper.contains("SEMESTER: 5") || upper.contains("SEMESTER - 5")) return 5;
        if (upper.contains("SIXTH SEMESTER") || upper.contains("6TH SEMESTER") || upper.contains("VI SEMESTER") || upper.contains("SEMESTER 6") || upper.contains("SEMESTER: 6") || upper.contains("SEMESTER - 6")) return 6;
        if (upper.contains("SEVENTH SEMESTER") || upper.contains("7TH SEMESTER") || upper.contains("VII SEMESTER") || upper.contains("SEMESTER 7") || upper.contains("SEMESTER: 7") || upper.contains("SEMESTER - 7")) return 7;
        if (upper.contains("EIGHTH SEMESTER") || upper.contains("8TH SEMESTER") || upper.contains("VIII SEMESTER") || upper.contains("SEMESTER 8") || upper.contains("SEMESTER: 8") || upper.contains("SEMESTER - 8")) return 8;

        // Try regex for explicit semester label (e.g. "Semester : 05" or "Semester: 3", ignoring GPAs like "Semester : 8.5")
        Matcher m = Pattern.compile("(?i)(?<!current\\s)Semester\\s*[:\\-]?\\s*0?([1-8])\\b(?!\\.\\d)").matcher(text);
        if (m.find()) {
            try {
                return Integer.parseInt(m.group(1));
            } catch (NumberFormatException ignored) {}
        }
        return null;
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
