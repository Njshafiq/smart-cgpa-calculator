package com.smartcgpa.service.impl;

import com.smartcgpa.service.FileStorageService;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

@Service
public class LocalFileStorageServiceImpl implements FileStorageService {

    private final Path basePath = Paths.get("uploads", "marksheets");

    public LocalFileStorageServiceImpl() {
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
        try {
            return new FileInputStream(new File(storagePath));
        } catch (Exception e) {
            throw new RuntimeException("Could not read stored file: " + e.getMessage(), e);
        }
    }

    @Override
    public void deleteFile(String storagePath) {
        try {
            Files.deleteIfExists(Paths.get(storagePath));
        } catch (Exception ignored) {}
    }

    private void validateFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("File cannot be empty");
        }
        if (file.getSize() > 10 * 1024 * 1024) {
            throw new IllegalArgumentException("File exceeds maximum allowed size of 10MB");
        }
        String contentType = file.getContentType();
        if (contentType == null || (!contentType.equals("application/pdf") &&
                !contentType.equals("image/png") &&
                !contentType.equals("image/jpeg") &&
                !contentType.equals("image/jpg"))) {
            throw new IllegalArgumentException("Unsupported file type. Only PDF, PNG, and JPEG files are allowed.");
        }
    }

    private String sanitizeFilename(String filename) {
        if (filename == null) return "file";
        return filename.replaceAll("[^a-zA-Z0-9.-]", "_");
    }
}

