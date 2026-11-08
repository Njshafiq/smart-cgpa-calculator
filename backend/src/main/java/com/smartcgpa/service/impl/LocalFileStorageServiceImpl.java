package com.smartcgpa.service.impl;

import com.smartcgpa.service.FileStorageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.UUID;

@Service
public class LocalFileStorageServiceImpl implements FileStorageService {

    private static final Logger log = LoggerFactory.getLogger(LocalFileStorageServiceImpl.class);

    private final Path basePath;

    public LocalFileStorageServiceImpl() {
        this("uploads/marksheets");
    }

    public LocalFileStorageServiceImpl(@Value("${app.storage.upload-dir:uploads/marksheets}") String uploadDir) {
        this.basePath = Paths.get(uploadDir);
        try {
            Files.createDirectories(basePath);
        } catch (Exception ignored) {}
    }

    @Override
    public StoredFile storeMarksheet(UUID userId, MultipartFile file) {
        validateFile(file);
        try {
            Path userDir = basePath.resolve(userId != null ? userId.toString() : "guest");
            Files.createDirectories(userDir);
            String filename = UUID.randomUUID() + "_" + sanitizeFilename(file.getOriginalFilename());
            Path target = userDir.resolve(filename);
            Files.copy(file.getInputStream(), target, StandardCopyOption.REPLACE_EXISTING);

            log.info("[AUDIT] Stored marksheet for user {}: originalFilename={}, size={} bytes, path={}",
                    userId != null ? userId : "GUEST", file.getOriginalFilename(), file.getSize(), target);

            return new StoredFile(
                    file.getOriginalFilename(),
                    target.toString(),
                    file.getContentType(),
                    file.getSize()
            );
        } catch (Exception e) {
            throw new RuntimeException("Could not store marksheet file: " + e.getMessage(), e);
        }
    }

    @Override
    public StoredFile storeEphemeral(MultipartFile file) {
        return storeMarksheet(null, file);
    }

    @Override
    public InputStream loadFile(String storagePath) {
        validateWithinStorageRoot(storagePath);
        try {
            return new FileInputStream(new File(storagePath));
        } catch (Exception e) {
            throw new RuntimeException("Could not read stored file: " + e.getMessage(), e);
        }
    }

    @Override
    public void deleteFile(String storagePath) {
        Path target = validateWithinStorageRoot(storagePath);
        try {
            boolean deleted = Files.deleteIfExists(target);
            if (deleted) {
                log.info("[AUDIT] Deleted stored marksheet file: {}", target);
            }
        } catch (Exception e) {
            log.error("[AUDIT] Failed to delete file {}: {}", target, e.getMessage());
        }
    }

    @Override
    public void deleteUserFile(UUID userId, String storagePath) {
        if (userId == null) {
            throw new SecurityException("User ID is required to authorize file deletion");
        }
        Path target = validateWithinStorageRoot(storagePath);
        Path userDir = basePath.resolve(userId.toString()).toAbsolutePath().normalize();

        if (!target.startsWith(userDir)) {
            log.warn("[SECURITY] User {} attempted unauthorized deletion of path {}", userId, storagePath);
            throw new SecurityException("Access denied: File does not belong to user " + userId);
        }

        try {
            boolean deleted = Files.deleteIfExists(target);
            if (deleted) {
                log.info("[AUDIT] User {} successfully deleted marksheet: {}", userId, target);
            }
        } catch (Exception e) {
            log.error("[AUDIT] Failed to delete user file {}: {}", target, e.getMessage());
        }
    }

    private Path validateWithinStorageRoot(String storagePath) {
        if (storagePath == null || storagePath.isBlank()) {
            throw new IllegalArgumentException("Storage path cannot be empty");
        }
        Path root = basePath.toAbsolutePath().normalize();
        Path target = Paths.get(storagePath).toAbsolutePath().normalize();

        if (!target.startsWith(root)) {
            log.error("[SECURITY] Path traversal attempt detected outside storage root: {}", storagePath);
            throw new SecurityException("Access denied: Target path is outside designated storage directory");
        }
        return target;
    }

    private void validateFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("File cannot be empty");
        }
        if (file.getSize() > 10 * 1024 * 1024) {
            throw new IllegalArgumentException("File exceeds maximum allowed size of 10MB");
        }

        String originalFilename = file.getOriginalFilename();
        if (originalFilename == null || originalFilename.isBlank()) {
            throw new IllegalArgumentException("Filename cannot be empty");
        }

        // 1. Validate file extension
        String ext = getFileExtension(originalFilename);
        if (ext == null || (!ext.equals("pdf") && !ext.equals("png") && !ext.equals("jpg") && !ext.equals("jpeg"))) {
            throw new IllegalArgumentException("Unsupported file extension. Only .pdf, .png, .jpg, and .jpeg files are allowed.");
        }

        // 2. Validate declared Content-Type header
        String contentType = file.getContentType();
        if (contentType == null) {
            throw new IllegalArgumentException("Content-Type header is required");
        }
        String normalizedContentType = contentType.toLowerCase(Locale.ROOT);
        if (!normalizedContentType.equals("application/pdf") &&
                !normalizedContentType.equals("image/png") &&
                !normalizedContentType.equals("image/jpeg") &&
                !normalizedContentType.equals("image/jpg")) {
            throw new IllegalArgumentException("Unsupported file type. Only PDF, PNG, and JPEG files are allowed.");
        }

        // 3. Inspect actual magic bytes from stream (without reading entire file into memory)
        byte[] header = new byte[16];
        int bytesRead;
        try (InputStream in = file.getInputStream()) {
            bytesRead = in.readNBytes(header, 0, 16);
        } catch (IOException e) {
            throw new IllegalArgumentException("Could not read file header for signature verification: " + e.getMessage(), e);
        }

        if (bytesRead < 4) {
            throw new IllegalArgumentException("File is corrupted or too small to be a valid document");
        }

        String detectedFormat = detectFormatFromMagicBytes(header, bytesRead);
        if (detectedFormat == null) {
            throw new IllegalArgumentException("Invalid file signature: file contents do not match any supported format (PDF, PNG, JPEG). Disguised or corrupted files are prohibited.");
        }

        // 4. Validate consistency between detected format, file extension, and declared Content-Type
        if ("PDF".equals(detectedFormat)) {
            if (!ext.equals("pdf") || !normalizedContentType.equals("application/pdf")) {
                throw new IllegalArgumentException("File signature mismatch: detected PDF content does not match declared extension (." + ext + ") or Content-Type (" + contentType + ").");
            }
        } else if ("PNG".equals(detectedFormat)) {
            if (!ext.equals("png") || !normalizedContentType.equals("image/png")) {
                throw new IllegalArgumentException("File signature mismatch: detected PNG content does not match declared extension (." + ext + ") or Content-Type (" + contentType + ").");
            }
        } else if ("JPEG".equals(detectedFormat)) {
            if ((!ext.equals("jpg") && !ext.equals("jpeg")) ||
                    (!normalizedContentType.equals("image/jpeg") && !normalizedContentType.equals("image/jpg"))) {
                throw new IllegalArgumentException("File signature mismatch: detected JPEG content does not match declared extension (." + ext + ") or Content-Type (" + contentType + ").");
            }
        }
    }

    private String getFileExtension(String filename) {
        int dotIdx = filename.lastIndexOf('.');
        if (dotIdx < 0 || dotIdx == filename.length() - 1) {
            return null;
        }
        return filename.substring(dotIdx + 1).toLowerCase(Locale.ROOT);
    }

    private String detectFormatFromMagicBytes(byte[] header, int bytesRead) {
        // PDF: %PDF- (0x25 0x50 0x44 0x46)
        if (bytesRead >= 4 &&
                header[0] == 0x25 &&
                header[1] == 0x50 &&
                header[2] == 0x44 &&
                header[3] == 0x46) {
            return "PDF";
        }

        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if (bytesRead >= 8 &&
                (header[0] & 0xFF) == 0x89 &&
                header[1] == 0x50 &&
                header[2] == 0x4E &&
                header[3] == 0x47 &&
                header[4] == 0x0D &&
                header[5] == 0x0A &&
                header[6] == 0x1A &&
                header[7] == 0x0A) {
            return "PNG";
        }

        // JPEG: FF D8 FF
        if (bytesRead >= 3 &&
                (header[0] & 0xFF) == 0xFF &&
                (header[1] & 0xFF) == 0xD8 &&
                (header[2] & 0xFF) == 0xFF) {
            return "JPEG";
        }

        return null;
    }

    private String sanitizeFilename(String filename) {
        if (filename == null) return "file";
        return filename.replaceAll("[^a-zA-Z0-9.-]", "_");
    }
}


