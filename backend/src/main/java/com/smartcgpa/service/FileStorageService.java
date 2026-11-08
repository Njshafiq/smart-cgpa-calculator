package com.smartcgpa.service;

import org.springframework.web.multipart.MultipartFile;
import java.io.InputStream;
import java.util.UUID;

public interface FileStorageService {
    record StoredFile(String originalFilename, String storagePath, String mimeType, long sizeBytes) {}

    StoredFile storeMarksheet(UUID userId, MultipartFile file);
    StoredFile storeEphemeral(MultipartFile file);
    InputStream loadFile(String storagePath);
    void deleteFile(String storagePath);
    void deleteUserFile(UUID userId, String storagePath);
}
