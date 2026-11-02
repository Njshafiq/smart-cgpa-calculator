package com.smartcgpa.service.evidence.impl;

import com.smartcgpa.dto.BoundingBoxDto;
import com.smartcgpa.dto.CurriculumEvidenceDto;
import com.smartcgpa.service.CurriculumLookupService;
import com.smartcgpa.service.evidence.CurriculumEvidenceRepository;
import jakarta.annotation.PostConstruct;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Repository
public class PdfBoxCurriculumEvidenceRepository implements CurriculumEvidenceRepository {

    private static final Logger log = LoggerFactory.getLogger(PdfBoxCurriculumEvidenceRepository.class);

    private final String configuredDir;
    private final CurriculumLookupService curriculumLookupService;
    private Path resolvedBaseDir;

    // In-memory cache for evidence: documentFilename -> (subjectCode -> CurriculumEvidenceDto)
    private final Map<String, Map<String, CurriculumEvidenceDto>> evidenceCache = new ConcurrentHashMap<>();

    private static final Pattern CODE_IN_LINE_PATTERN = Pattern.compile("(?<=^|\\s)([A-Z]{2,3}[0-9]{3,4})(?=\\s|$)");
    private static final Pattern CATEGORY_PATTERN = Pattern.compile("\\b(HSMC|BSC|ESC|PCC|PEC|OEC|MC|EEC|PROJ)\\b");

    public PdfBoxCurriculumEvidenceRepository(
            @Value("${app.curriculum.sources-dir:curriculum-sources}") String configuredDir,
            CurriculumLookupService curriculumLookupService
    ) {
        this.configuredDir = configuredDir;
        this.curriculumLookupService = curriculumLookupService;
    }

    @PostConstruct
    public void init() {
        this.resolvedBaseDir = resolveBaseDirectory(this.configuredDir);
        log.info("PdfBoxCurriculumEvidenceRepository initialized with sources directory: {}", this.resolvedBaseDir);
    }

    private Path resolveBaseDirectory(String dir) {
        Path direct = Paths.get(dir).toAbsolutePath().normalize();
        if (Files.exists(direct) && Files.isDirectory(direct)) {
            return direct;
        }

        // Try checking relative to project root if running from backend sub-folder
        Path parent = Paths.get("..", dir).toAbsolutePath().normalize();
        if (Files.exists(parent) && Files.isDirectory(parent)) {
            return parent;
        }

        // Fallback to direct path even if not yet existing
        return direct;
    }

    @Override
    public boolean hasDocument(String documentFilename) {
        if (documentFilename == null || documentFilename.isBlank()) {
            return false;
        }
        try {
            File file = resolveSafeFile(documentFilename);
            return file.exists() && file.isFile() && file.canRead();
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    @Override
    public Optional<CurriculumEvidenceDto> findEvidence(
            String university,
            String regulation,
            String department,
            String subjectCode,
            Integer semester
    ) {
        if (subjectCode == null || subjectCode.isBlank()) {
            return Optional.empty();
        }

        String code = subjectCode.trim().toUpperCase(Locale.ROOT);
        String reg = (regulation != null && !regulation.isBlank()) ? regulation.trim() : "2021";
        String dept = (department != null && !department.isBlank()) ? department.trim().toUpperCase(Locale.ROOT) : "CSE";
        String uni = (university != null && !university.isBlank()) ? university.trim() : "Anna University";

        String targetDoc = determineSourceDocument(reg, dept);
        if (targetDoc == null || !hasDocument(targetDoc)) {
            // If primary department doc not found, try fallback R2021_CSE_Revised.pdf if regulation 2021
            if ("2021".equals(reg) && hasDocument("R2021_CSE_Revised.pdf")) {
                targetDoc = "R2021_CSE_Revised.pdf";
            } else {
                return Optional.empty();
            }
        }

        // Check cache
        Map<String, CurriculumEvidenceDto> docCache = evidenceCache.computeIfAbsent(targetDoc, this::indexDocument);
        CurriculumEvidenceDto cached = docCache.get(code);

        if (cached != null) {
            return Optional.of(cached);
        }

        // Fallback: If not indexed in first scan (e.g., deeper in syllabus pages), search specific subject
        return searchSubjectInPdf(targetDoc, uni, reg, dept, code, semester);
    }

    private String determineSourceDocument(String regulation, String department) {
        if ("2021".equals(regulation)) {
            if (department.contains("IT")) {
                return "R2021_IT.pdf";
            }
            return "R2021_CSE_Revised.pdf";
        }
        return null;
    }

    private synchronized Map<String, CurriculumEvidenceDto> indexDocument(String documentFilename) {
        Map<String, CurriculumEvidenceDto> map = new HashMap<>();
        File file;
        try {
            file = resolveSafeFile(documentFilename);
        } catch (Exception e) {
            log.warn("Cannot resolve curriculum document {}: {}", documentFilename, e.getMessage());
            return map;
        }

        if (!file.exists()) {
            return map;
        }

        try (PDDocument document = Loader.loadPDF(file)) {
            int maxScanPages = Math.min(document.getNumberOfPages(), 35); // Curriculum tables are in first 35 pages

            for (int p = 1; p <= maxScanPages; p++) {
                final int pageNum = p;
                PDPage page = document.getPage(pageNum - 1);
                PDRectangle box = page.getCropBox() != null ? page.getCropBox() : page.getMediaBox();
                final float pageWidth = box.getWidth();
                final float pageHeight = box.getHeight();

                List<LinePositionHolder> lines = extractLinesWithPositions(document, pageNum);

                for (LinePositionHolder holder : lines) {
                    Matcher matcher = CODE_IN_LINE_PATTERN.matcher(holder.lineText);
                    while (matcher.find()) {
                        String matchedCode = matcher.group(1);
                        if (!map.containsKey(matchedCode)) {
                            // Lookup official info from catalog
                            Optional<CurriculumLookupService.SubjectInfo> catalogInfo =
                                    curriculumLookupService.lookupSubject("2021", matchedCode);

                            String subjectName = catalogInfo.map(CurriculumLookupService.SubjectInfo::subjectName)
                                    .orElseGet(() -> extractNameFromLine(holder.lineText, matchedCode));
                            BigDecimal credits = catalogInfo.map(CurriculumLookupService.SubjectInfo::defaultCredits)
                                    .orElseGet(() -> extractCreditsFromLine(holder.lineText));
                            String category = catalogInfo.map(CurriculumLookupService.SubjectInfo::category)
                                    .orElseGet(() -> extractCategoryFromLine(holder.lineText));
                            Integer sem = catalogInfo.map(CurriculumLookupService.SubjectInfo::semester).orElse(null);

                            BoundingBoxDto bbox = new BoundingBoxDto(
                                    holder.minX / pageWidth,
                                    holder.minY / pageHeight,
                                    (holder.maxX - holder.minX) / pageWidth,
                                    (holder.maxY - holder.minY) / pageHeight
                            );

                            CurriculumEvidenceDto evidence = new CurriculumEvidenceDto(
                                    "Anna University",
                                    "2021",
                                    catalogInfo.map(CurriculumLookupService.SubjectInfo::department).orElse("CSE"),
                                    sem,
                                    matchedCode,
                                    subjectName,
                                    credits,
                                    category,
                                    documentFilename,
                                    pageNum,
                                    holder.lineText,
                                    bbox,
                                    CurriculumEvidenceDto.STATUS_VERIFIED
                            );

                            map.put(matchedCode, evidence);
                        }
                    }
                }
            }
            log.info("Indexed {} curriculum subjects from {} (pages 1-{})", map.size(), documentFilename, maxScanPages);
        } catch (Exception e) {
            log.error("Failed to parse and index curriculum PDF {}: {}", documentFilename, e.getMessage());
        }

        return map;
    }

    private Optional<CurriculumEvidenceDto> searchSubjectInPdf(
            String documentFilename,
            String university,
            String regulation,
            String department,
            String subjectCode,
            Integer semester
    ) {
        File file;
        try {
            file = resolveSafeFile(documentFilename);
        } catch (Exception e) {
            return Optional.empty();
        }

        if (!file.exists()) {
            return Optional.empty();
        }

        try (PDDocument document = Loader.loadPDF(file)) {
            int numPages = document.getNumberOfPages();
            for (int p = 1; p <= numPages; p++) {
                final int pageNum = p;
                PDPage page = document.getPage(pageNum - 1);
                PDRectangle box = page.getCropBox() != null ? page.getCropBox() : page.getMediaBox();
                final float pageWidth = box.getWidth();
                final float pageHeight = box.getHeight();

                List<LinePositionHolder> lines = extractLinesWithPositions(document, pageNum);
                for (LinePositionHolder holder : lines) {
                    if (holder.lineText.contains(subjectCode)) {
                        Optional<CurriculumLookupService.SubjectInfo> catalogInfo =
                                curriculumLookupService.lookupSubject(regulation, subjectCode);

                        String subjectName = catalogInfo.map(CurriculumLookupService.SubjectInfo::subjectName)
                                .orElseGet(() -> extractNameFromLine(holder.lineText, subjectCode));
                        BigDecimal credits = catalogInfo.map(CurriculumLookupService.SubjectInfo::defaultCredits)
                                .orElseGet(() -> extractCreditsFromLine(holder.lineText));
                        String category = catalogInfo.map(CurriculumLookupService.SubjectInfo::category)
                                .orElseGet(() -> extractCategoryFromLine(holder.lineText));

                        BoundingBoxDto bbox = new BoundingBoxDto(
                                holder.minX / pageWidth,
                                holder.minY / pageHeight,
                                (holder.maxX - holder.minX) / pageWidth,
                                (holder.maxY - holder.minY) / pageHeight
                        );

                        CurriculumEvidenceDto evidence = new CurriculumEvidenceDto(
                                university,
                                regulation,
                                department,
                                semester,
                                subjectCode,
                                subjectName,
                                credits,
                                category,
                                documentFilename,
                                pageNum,
                                holder.lineText,
                                bbox,
                                CurriculumEvidenceDto.STATUS_VERIFIED
                        );

                        // Save into cache
                        Map<String, CurriculumEvidenceDto> cache = evidenceCache.computeIfAbsent(documentFilename, k -> new ConcurrentHashMap<>());
                        cache.put(subjectCode, evidence);

                        return Optional.of(evidence);
                    }
                }
            }
        } catch (Exception e) {
            log.error("Error searching subject {} in {}: {}", subjectCode, documentFilename, e.getMessage());
        }

        return Optional.empty();
    }

    @Override
    public byte[] renderPageImage(String documentFilename, int pageNumber, int dpi) {
        File file = resolveSafeFile(documentFilename);
        if (!file.exists() || !file.isFile()) {
            throw new IllegalArgumentException("Curriculum document not found: " + documentFilename);
        }

        int targetDpi = (dpi >= 72 && dpi <= 300) ? dpi : 150;

        try (PDDocument document = Loader.loadPDF(file)) {
            if (pageNumber < 1 || pageNumber > document.getNumberOfPages()) {
                throw new IllegalArgumentException("Invalid page number: " + pageNumber + ". Document has " + document.getNumberOfPages() + " pages.");
            }

            PDFRenderer renderer = new PDFRenderer(document);
            BufferedImage bim = renderer.renderImageWithDPI(pageNumber - 1, targetDpi);

            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            ImageIO.write(bim, "PNG", baos);
            return baos.toByteArray();
        } catch (IOException e) {
            log.error("Failed to render page {} from {}: {}", pageNumber, documentFilename, e.getMessage());
            throw new RuntimeException("Failed to render curriculum page image", e);
        }
    }

    private File resolveSafeFile(String documentFilename) {
        if (documentFilename == null || documentFilename.isBlank()) {
            throw new IllegalArgumentException("Filename must not be empty");
        }

        // Strict prevention of path traversal
        if (documentFilename.contains("..") || documentFilename.contains("/") || documentFilename.contains("\\")) {
            throw new IllegalArgumentException("Invalid document filename (path traversal prohibited): " + documentFilename);
        }

        Path target = this.resolvedBaseDir.resolve(documentFilename).normalize();
        if (!target.startsWith(this.resolvedBaseDir)) {
            throw new IllegalArgumentException("Access denied: File is outside curriculum sources directory");
        }

        return target.toFile();
    }

    private static class LinePositionHolder {
        String lineText;
        float minX = Float.MAX_VALUE;
        float minY = Float.MAX_VALUE;
        float maxX = 0;
        float maxY = 0;
    }

    private List<LinePositionHolder> extractLinesWithPositions(PDDocument document, int pageNum) throws IOException {
        List<LinePositionHolder> lineHolders = new ArrayList<>();

        PDFTextStripper stripper = new PDFTextStripper() {
            @Override
            protected void writeString(String text, List<TextPosition> textPositions) throws IOException {
                if (text != null && !text.isBlank() && textPositions != null && !textPositions.isEmpty()) {
                    LinePositionHolder holder = new LinePositionHolder();
                    holder.lineText = text.trim();

                    for (TextPosition tp : textPositions) {
                        float tx = tp.getXDirAdj();
                        float ty = tp.getYDirAdj();
                        float tw = tp.getWidthDirAdj();
                        float th = tp.getHeightDir();

                        if (tx < holder.minX) holder.minX = tx;
                        if (ty - th < holder.minY) holder.minY = ty - th;
                        if (tx + tw > holder.maxX) holder.maxX = tx + tw;
                        if (ty > holder.maxY) holder.maxY = ty;
                    }

                    lineHolders.add(holder);
                }
                super.writeString(text, textPositions);
            }
        };

        stripper.setStartPage(pageNum);
        stripper.setEndPage(pageNum);
        stripper.getText(document);

        return lineHolders;
    }

    private String extractCategoryFromLine(String text) {
        Matcher m = CATEGORY_PATTERN.matcher(text);
        if (m.find()) {
            return m.group(1);
        }
        return null;
    }

    private BigDecimal extractCreditsFromLine(String text) {
        // Anna University curriculum tables have format: [Category] [L] [T] [P] [Total Contact Periods] [Credits]
        // E.g., 'MC 3 0 0 3 0' -> 0 credits, 'PEC 2 0 2 4 3' -> 3 credits
        String[] tokens = text.split("\\s+");
        if (tokens.length >= 2) {
            String lastToken = tokens[tokens.length - 1];
            try {
                double c = Double.parseDouble(lastToken);
                return BigDecimal.valueOf(c);
            } catch (NumberFormatException ignored) {}
        }
        return null;
    }

    private String extractNameFromLine(String text, String code) {
        int idx = text.indexOf(code);
        if (idx >= 0) {
            String rest = text.substring(idx + code.length()).trim();
            // Trim leading/trailing categories or numbers
            Matcher catMatcher = CATEGORY_PATTERN.matcher(rest);
            if (catMatcher.find()) {
                rest = rest.substring(0, catMatcher.start()).trim();
            }
            if (!rest.isBlank()) {
                return rest;
            }
        }
        return "Subject " + code;
    }
}

