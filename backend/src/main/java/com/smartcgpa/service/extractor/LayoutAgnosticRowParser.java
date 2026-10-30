package com.smartcgpa.service.extractor;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class LayoutAgnosticRowParser {

    private static final Pattern CODE_PATTERN = Pattern.compile("\\b([A-Za-z]{2,4}\\d{3,4})\\b");
    private static final Pattern GRADE_PATTERN = Pattern.compile("(?:^|\\s)(O|A\\+|A|B\\+|B|C|RA|SA|W|U)(?:$|\\s)", Pattern.CASE_INSENSITIVE);
    private static final Pattern CREDIT_PATTERN = Pattern.compile("(?:^|\\s)([0-9](?:\\.[0-9])?)(?:$|\\s)");

    public record ParsedRow(String subjectCode, String subjectName, java.math.BigDecimal credits, String grade, String rawLine) {}

    /**
     * Parses arbitrary OCR lines by tolerating leading serial numbers, pipe delimiters,
     * status words ("Pass", "Fail"), and column reorderings.
     */
    public static ParsedRow parseLine(String line) {
        if (line == null) return null;
        String cleaned = line.replace("|", " ").replaceAll("\\s+", " ").trim();
        if (cleaned.isEmpty()) return null;

        // Skip headers or disclaimers
        String lower = cleaned.toLowerCase(Locale.ROOT);
        if (lower.contains("subject code") || lower.contains("subject name") || lower.contains("examination result")
                || lower.contains("register no") || lower.contains("disclaimer") || lower.contains("passed:") || lower.contains("arrear result")) {
            return null;
        }

        // 1. Locate Subject Code
        Matcher codeMatcher = CODE_PATTERN.matcher(cleaned);
        if (!codeMatcher.find()) {
            return null;
        }
        String subjectCode = codeMatcher.group(1).toUpperCase(Locale.ROOT);

        // 2. Locate Grade
        // Search for grade token after code first, or in line
        Matcher gradeMatcher = GRADE_PATTERN.matcher(cleaned);
        String grade = null;
        int gradeStart = -1;
        while (gradeMatcher.find()) {
            int tokenStart = gradeMatcher.start(1);
            int tokenEnd = gradeMatcher.end(1);
            if (tokenStart >= codeMatcher.end()) {
                grade = gradeMatcher.group(1).toUpperCase(Locale.ROOT);
                gradeStart = tokenStart;
                break; // Take first grade token following the subject code
            }
        }
        if (grade == null) {
            // Check before code if reordered
            gradeMatcher.reset();
            while (gradeMatcher.find()) {
                int tokenEnd = gradeMatcher.end(1);
                if (tokenEnd <= codeMatcher.start()) {
                    grade = gradeMatcher.group(1).toUpperCase(Locale.ROOT);
                    gradeStart = gradeMatcher.start(1);
                }
            }
        }
        if (grade == null) {
            return null;
        }

        // 3. Locate Credits (if present in row)
        java.math.BigDecimal credits = null;
        Matcher creditMatcher = CREDIT_PATTERN.matcher(cleaned);
        while (creditMatcher.find()) {
            // Must not overlap code or serial number at start
            if (creditMatcher.start() >= codeMatcher.end() && creditMatcher.end() <= gradeStart) {
                try {
                    credits = new java.math.BigDecimal(creditMatcher.group(1));
                    break;
                } catch (Exception ignored) {}
            }
        }

        // 4. Extract Subject Name (between code and grade if present)
        String subjectName = "Subject " + subjectCode;
        if (gradeStart > codeMatcher.end()) {
            String between = cleaned.substring(codeMatcher.end(), gradeStart).trim();
            // Remove credits if present in between
            if (credits != null) {
                between = between.replace(credits.toString(), "").trim();
            }
            if (!between.isEmpty() && between.length() > 2) {
                subjectName = between;
            }
        }

        return new ParsedRow(subjectCode, subjectName, credits, grade, cleaned);
    }
}
