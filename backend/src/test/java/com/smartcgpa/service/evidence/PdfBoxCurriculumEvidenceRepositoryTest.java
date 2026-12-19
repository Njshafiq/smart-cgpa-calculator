package com.smartcgpa.service.evidence;

import com.smartcgpa.dto.BoundingBoxDto;
import com.smartcgpa.dto.CurriculumEvidenceDto;
import com.smartcgpa.service.impl.CurriculumLookupServiceImpl;
import com.smartcgpa.service.evidence.impl.PdfBoxCurriculumEvidenceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.util.Optional;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;

import static org.junit.jupiter.api.Assertions.*;

class PdfBoxCurriculumEvidenceRepositoryTest {

    private PdfBoxCurriculumEvidenceRepository repository;

    @BeforeEach
    void setUp() {
        CurriculumLookupServiceImpl lookupService = new CurriculumLookupServiceImpl();
        lookupService.init();

        repository = new PdfBoxCurriculumEvidenceRepository("curriculum-sources", lookupService);
        repository.init();
        // Indexing is now asynchronous/non-blocking (findEvidence returns
        // empty while warming up instead of scanning inside a parse
        // request), so tests wait for the background index explicitly.
        assertTrue(repository.awaitIndexing("R2021_CSE_Revised.pdf", 60, java.util.concurrent.TimeUnit.SECONDS),
                "Background curriculum index must complete");
    }

    @Test
    @DisplayName("Locates official evidence for MX3089: 0 credits, Category MC, R2021_CSE_Revised.pdf, page 9")
    void testMx3089Evidence() {
        Optional<CurriculumEvidenceDto> evidenceOpt = repository.findEvidence(
                "Anna University", "2021", "CSE", "MX3089", 6
        );

        assertTrue(evidenceOpt.isPresent(), "Evidence must be present for MX3089");
        CurriculumEvidenceDto ev = evidenceOpt.get();

        assertEquals("MX3089", ev.subjectCode());
        assertEquals(0, ev.credits().compareTo(BigDecimal.ZERO), "MX3089 must have 0 credits");
        assertEquals("R2021_CSE_Revised.pdf", ev.sourceDocument());
        assertEquals(9, ev.sourcePage(), "MX3089 curriculum table row is on page 9");
        assertTrue(ev.textExcerpt().contains("MX3089"));
        assertTrue(ev.textExcerpt().contains("Industrial Safety"));
        assertEquals(CurriculumEvidenceDto.STATUS_VERIFIED, ev.verificationStatus());

        BoundingBoxDto bbox = ev.boundingBox();
        assertNotNull(bbox, "Bounding box must be present");
        assertTrue(bbox.x() >= 0 && bbox.x() <= 1.0f);
        assertTrue(bbox.y() >= 0 && bbox.y() <= 1.0f);
        assertTrue(bbox.width() > 0 && bbox.width() <= 1.0f);
        assertTrue(bbox.height() > 0 && bbox.height() <= 1.0f);
    }

    @Test
    @DisplayName("Locates official evidence for OBT351: 3 credits, Category OEC, R2021_CSE_Revised.pdf, page 14")
    void testObt351Evidence() {
        Optional<CurriculumEvidenceDto> evidenceOpt = repository.findEvidence(
                "Anna University", "2021", "CSE", "OBT351", null
        );

        assertTrue(evidenceOpt.isPresent(), "Evidence must be present for OBT351");
        CurriculumEvidenceDto ev = evidenceOpt.get();

        assertEquals("OBT351", ev.subjectCode());
        assertEquals(0, ev.credits().compareTo(BigDecimal.valueOf(3.0)));
        assertEquals("R2021_CSE_Revised.pdf", ev.sourceDocument());
        assertEquals(14, ev.sourcePage(), "OBT351 open elective is on page 14");
        assertTrue(ev.textExcerpt().contains("OBT351"));
        assertTrue(ev.textExcerpt().contains("Food, Nutrition and Health"));
    }

    @Test
    @DisplayName("Locates official evidence for CCS341: 3 credits, Category PEC, R2021_CSE_Revised.pdf, page 12")
    void testCcs341Evidence() {
        Optional<CurriculumEvidenceDto> evidenceOpt = repository.findEvidence(
                "Anna University", "2021", "CSE", "CCS341", null
        );

        assertTrue(evidenceOpt.isPresent());
        CurriculumEvidenceDto ev = evidenceOpt.get();
        assertEquals("CCS341", ev.subjectCode());
        assertEquals(12, ev.sourcePage());
        assertEquals(0, ev.credits().compareTo(BigDecimal.valueOf(3.0)));
    }

    @Test
    @DisplayName("Locates official evidence for HS3152: 3 credits, Category HSMC, R2021_CSE_Revised.pdf, page 5")
    void testHs3152Evidence() {
        Optional<CurriculumEvidenceDto> evidenceOpt = repository.findEvidence(
                "Anna University", "2021", "CSE", "HS3152", 1
        );

        assertTrue(evidenceOpt.isPresent());
        CurriculumEvidenceDto ev = evidenceOpt.get();
        assertEquals("HS3152", ev.subjectCode());
        assertEquals(5, ev.sourcePage());
    }

    @Test
    @DisplayName("Locates official evidence for GE3272 and PH3256")
    void testGe3272Evidence() {
        Optional<CurriculumEvidenceDto> ev1 = repository.findEvidence("Anna University", "2021", "CSE", "GE3272", 2);
        Optional<CurriculumEvidenceDto> ev2 = repository.findEvidence("Anna University", "2021", "CSE", "PH3256", 2);

        assertTrue(ev1.isPresent(), "GE3272 evidence must be present");
        assertEquals("GE3272", ev1.get().subjectCode());
        assertEquals(0, ev1.get().credits().compareTo(BigDecimal.valueOf(2.0)), "GE3272 credits must be 2.0");

        assertTrue(ev2.isPresent(), "PH3256 evidence must be present");
        assertEquals("PH3256", ev2.get().subjectCode());
        assertEquals("Physics for Information Science", ev2.get().subjectName());
        assertEquals(0, ev2.get().credits().compareTo(BigDecimal.valueOf(3.0)), "PH3256 credits must be 3.0");
    }

    @Test
    @DisplayName("Unknown subject code returns Optional.empty()")
    void testUnknownCodeReturnsEmpty() {
        Optional<CurriculumEvidenceDto> evidenceOpt = repository.findEvidence(
                "Anna University", "2021", "CSE", "UNKNOWN999", 1
        );
        assertTrue(evidenceOpt.isEmpty());
    }

    @Test
    @DisplayName("Unknown code is negative-cached: repeat lookups do not rescan the PDF")
    void testUnknownCodeNegativeCached() {
        assertTrue(repository.findEvidence("Anna University", "2021", "CSE", "UNKNOWN999", 1).isEmpty());
        assertTrue(repository.isNegativeCached("R2021_CSE_Revised.pdf", "UNKNOWN999"),
                "Miss against a completed index must be negative-cached");

        long startNanos = System.nanoTime();
        assertTrue(repository.findEvidence("Anna University", "2021", "CSE", "UNKNOWN999", 1).isEmpty());
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
        assertTrue(elapsedMs < 1_000,
                "Negative-cached lookup must be immediate, not a full-PDF scan (took " + elapsedMs + "ms)");
    }

    @Test
    @DisplayName("Security: Path traversal attempts are rejected with IllegalArgumentException")
    void testPathTraversalRejected() {
        assertThrows(IllegalArgumentException.class, () -> repository.renderPageImage("../secret.txt", 1, 150));
        assertThrows(IllegalArgumentException.class, () -> repository.renderPageImage("..\\secret.txt", 1, 150));
        assertThrows(IllegalArgumentException.class, () -> repository.renderPageImage("/etc/passwd", 1, 150));
    }

    @Test
    @DisplayName("Renders PDF page to valid image bytes")
    void testRenderPageImage() throws Exception {
        byte[] imageBytes = repository.renderPageImage("R2021_CSE_Revised.pdf", 9, 150);
        assertNotNull(imageBytes);
        assertTrue(imageBytes.length > 1000, "Rendered page must have substantial byte size");

        BufferedImage img = ImageIO.read(new ByteArrayInputStream(imageBytes));
        assertNotNull(img, "Image bytes must decode into a valid BufferedImage");
        assertTrue(img.getWidth() > 500);
        assertTrue(img.getHeight() > 500);
    }

    @Test
    @DisplayName("Invalid page number throws IllegalArgumentException")
    void testInvalidPageThrows() {
        assertThrows(IllegalArgumentException.class, () -> repository.renderPageImage("R2021_CSE_Revised.pdf", 9999, 150));
        assertThrows(IllegalArgumentException.class, () -> repository.renderPageImage("R2021_CSE_Revised.pdf", 0, 150));
    }
}

