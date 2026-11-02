package com.smartcgpa.service.evidence;

import com.smartcgpa.controller.CurriculumEvidenceController;
import com.smartcgpa.dto.BoundingBoxDto;
import com.smartcgpa.dto.CurriculumEvidenceDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;

class CurriculumEvidenceControllerTest {

    private CurriculumEvidenceRepository evidenceRepository;
    private CurriculumEvidenceController controller;

    @BeforeEach
    void setUp() {
        evidenceRepository = Mockito.mock(CurriculumEvidenceRepository.class);
        controller = new CurriculumEvidenceController(evidenceRepository);
    }

    @Test
    @DisplayName("GET /api/curriculum/evidence returns 200 with CurriculumEvidenceDto when found")
    void testGetEvidenceFound() {
        CurriculumEvidenceDto sample = new CurriculumEvidenceDto(
                "Anna University", "2021", "CSE", 6, "MX3089", "Industrial Safety",
                BigDecimal.ZERO, "MC", "R2021_CSE_Revised.pdf", 9,
                "5. MX3089 Industrial Safety MC 3 0 0 3 0",
                new BoundingBoxDto(0.1f, 0.6f, 0.8f, 0.05f),
                CurriculumEvidenceDto.STATUS_VERIFIED
        );

        when(evidenceRepository.findEvidence(anyString(), anyString(), anyString(), eq("MX3089"), any()))
                .thenReturn(Optional.of(sample));

        ResponseEntity<CurriculumEvidenceDto> response = controller.getEvidence(
                "Anna University", "2021", "CSE", "MX3089", 6
        );

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals("MX3089", response.getBody().subjectCode());
        assertEquals(0, response.getBody().credits().compareTo(BigDecimal.ZERO));
    }

    @Test
    @DisplayName("GET /api/curriculum/evidence returns 404 when not found")
    void testGetEvidenceNotFound() {
        when(evidenceRepository.findEvidence(anyString(), anyString(), anyString(), eq("UNKNOWN"), any()))
                .thenReturn(Optional.empty());

        ResponseEntity<CurriculumEvidenceDto> response = controller.getEvidence(
                "Anna University", "2021", "CSE", "UNKNOWN", 1
        );

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
    }

    @Test
    @DisplayName("GET /api/curriculum/page-image returns 200 with image bytes when document exists")
    void testGetPageImage() {
        byte[] dummyBytes = new byte[]{1, 2, 3, 4};
        when(evidenceRepository.hasDocument("R2021_CSE_Revised.pdf")).thenReturn(true);
        when(evidenceRepository.renderPageImage("R2021_CSE_Revised.pdf", 9, 150)).thenReturn(dummyBytes);

        ResponseEntity<byte[]> response = controller.getPageImage("R2021_CSE_Revised.pdf", 9, 150);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertArrayEquals(dummyBytes, response.getBody());
        assertTrue(response.getHeaders().getContentType().toString().contains("image/png"));
    }

    @Test
    @DisplayName("GET /api/curriculum/page-image returns 404 when document does not exist")
    void testGetPageImageNotFound() {
        when(evidenceRepository.hasDocument("nonexistent.pdf")).thenReturn(false);

        ResponseEntity<byte[]> response = controller.getPageImage("nonexistent.pdf", 1, 150);
        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
    }
}

