package com.smartcgpa.service;

import com.smartcgpa.service.impl.LocalFileStorageServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class LocalFileStorageServiceTest {

    private LocalFileStorageServiceImpl storageService;

    @TempDir
    Path tempUploadDir;

    // Standard valid file header byte vectors
    private static final byte[] VALID_PDF_BYTES = "%PDF-1.4\n%âãÏÓ\n1 0 obj\n<<>>\nendobj\ntrailer\n<<>>\n%%EOF".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] VALID_PNG_BYTES = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52};
    private static final byte[] VALID_JPEG_BYTES = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00, 0x10, 0x4A, 0x46, 0x49, 0x46, 0x00, 0x01};

    // Malicious / Disguised byte vectors
    private static final byte[] DISGUISED_SHELL_SCRIPT = "#!/bin/bash\necho 'malicious shell script execution'\n".getBytes(StandardCharsets.UTF_8);
    private static final byte[] DISGUISED_HTML = "<!DOCTYPE html><html><script>alert('xss')</script></html>".getBytes(StandardCharsets.UTF_8);
    private static final byte[] DISGUISED_EXECUTABLE = new byte[]{(byte) 0x4D, (byte) 0x5A, (byte) 0x90, 0x00, 0x03, 0x00, 0x00, 0x00}; // Windows MZ header

    @BeforeEach
    void setUp() {
        storageService = new LocalFileStorageServiceImpl(tempUploadDir.toString());
    }

    @Test
    @DisplayName("Should accept valid PDF with authentic magic bytes, .pdf extension, and application/pdf Content-Type")
    void shouldAcceptValidPdf() {
        MockMultipartFile file = new MockMultipartFile("file", "sem1_marksheet.pdf", "application/pdf", VALID_PDF_BYTES);
        FileStorageService.StoredFile stored = storageService.storeMarksheet(UUID.randomUUID(), file);

        assertNotNull(stored);
        assertEquals("sem1_marksheet.pdf", stored.originalFilename());
        assertTrue(stored.storagePath().endsWith(".pdf"));
    }

    @Test
    @DisplayName("Should accept valid PNG with authentic magic bytes, .png extension, and image/png Content-Type")
    void shouldAcceptValidPng() {
        MockMultipartFile file = new MockMultipartFile("file", "marksheet_scan.png", "image/png", VALID_PNG_BYTES);
        FileStorageService.StoredFile stored = storageService.storeMarksheet(UUID.randomUUID(), file);

        assertNotNull(stored);
        assertEquals("marksheet_scan.png", stored.originalFilename());
    }

    @Test
    @DisplayName("Should accept valid JPEG with authentic magic bytes, .jpg extension, and image/jpeg Content-Type")
    void shouldAcceptValidJpeg() {
        MockMultipartFile file = new MockMultipartFile("file", "photo.jpg", "image/jpeg", VALID_JPEG_BYTES);
        FileStorageService.StoredFile stored = storageService.storeMarksheet(UUID.randomUUID(), file);

        assertNotNull(stored);
        assertEquals("photo.jpg", stored.originalFilename());
    }

    @Test
    @DisplayName("Should reject disguised shell script spoofing application/pdf Content-Type")
    void shouldRejectDisguisedShellScript() {
        MockMultipartFile file = new MockMultipartFile("file", "grades.pdf", "application/pdf", DISGUISED_SHELL_SCRIPT);
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                storageService.storeMarksheet(UUID.randomUUID(), file));
        assertTrue(ex.getMessage().contains("Invalid file signature"));
    }

    @Test
    @DisplayName("Should reject disguised HTML/XSS file spoofing application/pdf Content-Type")
    void shouldRejectDisguisedHtml() {
        MockMultipartFile file = new MockMultipartFile("file", "report.pdf", "application/pdf", DISGUISED_HTML);
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                storageService.storeMarksheet(UUID.randomUUID(), file));
        assertTrue(ex.getMessage().contains("Invalid file signature"));
    }

    @Test
    @DisplayName("Should reject Windows executable binary disguised as image/png")
    void shouldRejectDisguisedExecutable() {
        MockMultipartFile file = new MockMultipartFile("file", "scan.png", "image/png", DISGUISED_EXECUTABLE);
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                storageService.storeMarksheet(UUID.randomUUID(), file));
        assertTrue(ex.getMessage().contains("Invalid file signature"));
    }

    @Test
    @DisplayName("Should reject extension mismatch (PNG binary declared as .pdf with application/pdf)")
    void shouldRejectExtensionMismatch() {
        // Authentic PNG bytes sent with .pdf filename and application/pdf header
        MockMultipartFile file = new MockMultipartFile("file", "spoofed.pdf", "application/pdf", VALID_PNG_BYTES);
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                storageService.storeMarksheet(UUID.randomUUID(), file));
        assertTrue(ex.getMessage().contains("File signature mismatch"));
    }

    @Test
    @DisplayName("Should reject declared Content-Type mismatch (authentic PDF declared as image/png)")
    void shouldRejectDeclaredContentTypeMismatch() {
        MockMultipartFile file = new MockMultipartFile("file", "mismatch.pdf", "image/png", VALID_PDF_BYTES);
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                storageService.storeMarksheet(UUID.randomUUID(), file));
        assertTrue(ex.getMessage().contains("File signature mismatch"));
    }

    @Test
    @DisplayName("Should reject unsupported file extensions like .exe, .sh, .html even if Content-Type is valid")
    void shouldRejectUnsupportedExtension() {
        MockMultipartFile file = new MockMultipartFile("file", "malicious.sh", "application/pdf", VALID_PDF_BYTES);
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                storageService.storeMarksheet(UUID.randomUUID(), file));
        assertTrue(ex.getMessage().contains("Unsupported file extension"));
    }

    @Test
    @DisplayName("Should reject corrupted or truncated file under 4 bytes")
    void shouldRejectTruncatedFile() {
        byte[] tinyBytes = new byte[]{0x25, 0x50}; // Only 2 bytes
        MockMultipartFile file = new MockMultipartFile("file", "corrupt.pdf", "application/pdf", tinyBytes);
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                storageService.storeMarksheet(UUID.randomUUID(), file));
        assertTrue(ex.getMessage().contains("corrupted or too small"));
    }

    @Test
    @DisplayName("Should reject file exceeding 10MB limit")
    void shouldRejectOversizedFile() {
        byte[] oversized = new byte[10 * 1024 * 1024 + 1];
        MockMultipartFile file = new MockMultipartFile("file", "huge.pdf", "application/pdf", oversized);
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                storageService.storeMarksheet(UUID.randomUUID(), file));
        assertTrue(ex.getMessage().contains("exceeds maximum allowed size"));
    }

    @Test
    @DisplayName("Should block path traversal attempt outside storage directory during delete")
    void shouldBlockPathTraversalDuringDelete() {
        assertThrows(SecurityException.class, () ->
                storageService.deleteFile("../../windows/system32/cmd.exe"));
    }

    @Test
    @DisplayName("Should block unauthorized user from deleting another user's marksheet")
    void shouldBlockCrossUserFileDeletion() {
        UUID ownerId = UUID.randomUUID();
        UUID attackerId = UUID.randomUUID();

        MockMultipartFile file = new MockMultipartFile("file", "marksheet.pdf", "application/pdf", VALID_PDF_BYTES);
        FileStorageService.StoredFile stored = storageService.storeMarksheet(ownerId, file);

        SecurityException ex = assertThrows(SecurityException.class, () ->
                storageService.deleteUserFile(attackerId, stored.storagePath()));
        assertTrue(ex.getMessage().contains("Access denied"));

        // File must still exist, and owner can delete it successfully
        assertDoesNotThrow(() -> storageService.deleteUserFile(ownerId, stored.storagePath()));
    }
}

