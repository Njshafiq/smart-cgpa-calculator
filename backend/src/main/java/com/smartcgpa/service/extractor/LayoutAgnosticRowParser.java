package com.smartcgpa.service.extractor;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * University-agnostic table row parser.
 * Extracts subject codes, subject names, credits, grades, status, and marks
 * from arbitrary printed or handwritten marksheet tables.
 */
public class LayoutAgnosticRowParser {

    // Matches alphanumeric course codes across universities (e.g. CS3351, 18CS51, MATH101, EC-301, 21CS32)
    private static final Pattern CODE_PATTERN = Pattern.compile(
            "\\b([A-Za-z]{1,5}[-_]?\\d{1,5}[A-Za-z]?|\\d{1,3}[A-Za-z]{1,4}\\d{1,4}[A-Za-z]?)\\b"
    );

    // Standard letter grades across universities (S, O, A+, A, B+, B, C+, C, P, D, E, F, RA, SA, W, WD, WC, U, AB)
    private static final Pattern GRADE_PATTERN = Pattern.compile(
            "(?:^|\\s)(O|A\\+|A|B\\+|B|C\\+|C|P|S|D|E|F|RA|SA|WD|WC|W|U|AB|BT|AT|Bt|At|BE|AE)(?:$|\\s)",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern STATUS_PATTERN = Pattern.compile(
            "(?:^|\\s)(PASS|FAIL|RA|COMPLETED|CLEARED|ABSENT)(?:$|\\s)",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern CREDIT_PATTERN = Pattern.compile("(?:^|\\s)([0-9](?:\\.[0-9])?)(?:$|\\s)");

    // Matches up to 3 numbers between 0 and 100 representing Internal, External, Total marks
    private static final Pattern MARKS_PATTERN = Pattern.compile("\\b(\\d{1,3})\\s+(\\d{1,3})(?:\\s+(\\d{1,3}))?\\b");

    public record ParsedRow(
            String subjectCode,
            String subjectName,
            BigDecimal credits,
            String grade,
            String status,
            BigDecimal internalMarks,
            BigDecimal externalMarks,
            BigDecimal totalMarks,
            String rawLine
    ) {
        // Backward-compatible 5-arg constructor
        public ParsedRow(String subjectCode, String subjectName, BigDecimal credits, String grade, String rawLine) {
            this(subjectCode, subjectName, credits, grade, null, null, null, null, rawLine);
        }
    }

    /**
     * Parses arbitrary OCR lines by tolerating leading serial numbers, pipe delimiters,
     * status words ("Pass", "Fail"), column reorderings, marks columns, and handwritten entries.
     */
    public static ParsedRow parseLine(String line) {
        if (line == null) return null;
        String cleaned = line.replace("|", " ").replaceAll("\\s+", " ").trim();
        if (cleaned.isEmpty()) return null;

        // Skip headers, comments, or disclaimers
        String lower = cleaned.toLowerCase(Locale.ROOT);
        if (isHeaderOrStopPhrase(lower)) {
            return null;
        }

        // Detect status if present
        String status = null;
        Matcher statusMatcher = STATUS_PATTERN.matcher(cleaned);
        if (statusMatcher.find()) {
            status = statusMatcher.group(1).toUpperCase(Locale.ROOT);
        }

        // 1. Locate Subject Code
        Matcher codeMatcher = CODE_PATTERN.matcher(cleaned);
        if (codeMatcher.find()) {
            String subjectCode = codeMatcher.group(1).toUpperCase(Locale.ROOT);

            // 2. Locate Grade
            Matcher gradeMatcher = GRADE_PATTERN.matcher(cleaned);
            String grade = null;
            int gradeStart = -1;
            while (gradeMatcher.find()) {
                int tokenStart = gradeMatcher.start(1);
                if (tokenStart >= codeMatcher.end()) {
                    grade = cleanGrade(gradeMatcher.group(1));
                    gradeStart = tokenStart;
                    break;
                }
            }
            if (grade == null) {
                // Check before code if reordered
                gradeMatcher.reset();
                while (gradeMatcher.find()) {
                    int tokenEnd = gradeMatcher.end(1);
                    if (tokenEnd <= codeMatcher.start()) {
                        grade = cleanGrade(gradeMatcher.group(1));
                        gradeStart = gradeMatcher.start(1);
                    }
                }
            }

            if (grade != null) {
                // 3. Locate Credits (if present in row)
                BigDecimal credits = null;
                Matcher creditMatcher = CREDIT_PATTERN.matcher(cleaned);
                while (creditMatcher.find()) {
                    if (creditMatcher.start() >= codeMatcher.end() && creditMatcher.end() <= gradeStart) {
                        try {
                            credits = new BigDecimal(creditMatcher.group(1));
                            break;
                        } catch (Exception ignored) {}
                    }
                }
                if (credits == null) {
                    creditMatcher.reset();
                    while (creditMatcher.find()) {
                        if (creditMatcher.start() >= gradeStart) {
                            try {
                                credits = new BigDecimal(creditMatcher.group(1));
                                break;
                            } catch (Exception ignored) {}
                        }
                    }
                }

                // 4. Locate Numerical Marks (Internal, External, Total)
                BigDecimal internalMarks = null;
                BigDecimal externalMarks = null;
                BigDecimal totalMarks = null;
                Matcher marksMatcher = MARKS_PATTERN.matcher(cleaned);
                if (marksMatcher.find() && marksMatcher.start() >= codeMatcher.end()) {
                    try {
                        String m1 = marksMatcher.group(1);
                        String m2 = marksMatcher.group(2);
                        String m3 = marksMatcher.group(3);
                        int val1 = Integer.parseInt(m1);
                        int val2 = Integer.parseInt(m2);
                        if (val1 <= 100 && val2 <= 100) {
                            if (m3 != null) {
                                int val3 = Integer.parseInt(m3);
                                if (val3 <= 100) {
                                    internalMarks = new BigDecimal(val1);
                                    externalMarks = new BigDecimal(val2);
                                    totalMarks = new BigDecimal(val3);
                                }
                            } else {
                                internalMarks = new BigDecimal(val1);
                                totalMarks = new BigDecimal(val2);
                            }
                        }
                    } catch (Exception ignored) {}
                }

                // 5. Extract Subject Name (between code and grade if present)
                String subjectName = "Subject " + subjectCode;
                if (gradeStart > codeMatcher.end()) {
                    String between = cleaned.substring(codeMatcher.end(), gradeStart).trim();
                    if (credits != null) {
                        between = between.replace(credits.toString(), "").trim();
                    }
                    if (status != null) {
                        between = between.replace(status, "").trim();
                    }
                    if (!between.isEmpty() && between.length() > 2) {
                        subjectName = between;
                    }
                }

                return new ParsedRow(subjectCode, subjectName, credits, grade, status, internalMarks, externalMarks, totalMarks, cleaned);
            }
        }

        // 1b. Fallback for handwritten counselling records where code is absent or unparseable,
        // but subject name and grade are present in the table row
        Matcher fallbackGradeMatcher = GRADE_PATTERN.matcher(cleaned);
        if (fallbackGradeMatcher.find()) {
            String grade = cleanGrade(fallbackGradeMatcher.group(1));
            int gradeStart = fallbackGradeMatcher.start(1);

            String candidateName = cleaned.substring(0, gradeStart).trim();
            // Remove leading serial numbers, pipes, symbols: e.g. "1.", "1 |", "ol _|"
            candidateName = candidateName.replaceAll("^[0-9\\|\\s\\._\\-\\:]+", "").trim();

            if (candidateName.length() >= 3 && !isHeaderOrStopPhrase(candidateName.toLowerCase(Locale.ROOT))) {
                return new ParsedRow("", candidateName, null, grade, status, null, null, null, cleaned);
            }
        }

        return null;
    }

    public static String cleanGrade(String raw) {
        if (raw == null) return "";
        String grade = raw.trim().toUpperCase(Locale.ROOT);
        if (grade.equals("OO") || grade.equals("0") || grade.equals("O0") || grade.equals("OT")) {
            return "O";
        }
        if (grade.equals("BE") || grade.equals("BT") || grade.equals("B7") || grade.equals("B*")) {
            return "B+";
        }
        if (grade.equals("AE") || grade.equals("AT") || grade.equals("A7") || grade.equals("A*")) {
            return "A+";
        }
        return grade;
    }

    private static boolean isHeaderOrStopPhrase(String lower) {
        return lower.contains("subject code") || lower.contains("subject name") || lower.contains("examination result")
                || lower.contains("register no") || lower.contains("disclaimer") || lower.contains("passed:")
                || lower.contains("arrear result") || lower.contains("counsellor") || lower.contains("counselor")
                || lower.contains("comments by") || lower.contains("signature of") || lower.contains("academic excellence")
                || lower.contains("percentage / gpa") || lower.contains("percentage/gpa") || lower.contains("examination marks")
                || lower.contains("university examination") || lower.contains("statement of marks");
    }
}
