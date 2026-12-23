package com.kishan.backend.knowledge;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.*;
import java.util.UUID;

/**
 * Local object storage abstraction with strict path-traversal protection.
 * Can be swapped with an S3/GCS implementation without changing KnowledgeService.
 */
@Service
public class ObjectStorageService {

    private final Path baseDir;

    public ObjectStorageService(@Value("${app.storage.local-dir:./data/uploads}") String localDir) {
        this.baseDir = Paths.get(localDir).toAbsolutePath().normalize();
    }

    public String store(UUID businessId, UUID documentId, String safeExtension, byte[] content) {
        try {
            Path tenantDir = baseDir.resolve(businessId.toString()).normalize();
            if (!tenantDir.startsWith(baseDir)) {
                throw new SecurityException("Invalid storage path");
            }
            Files.createDirectories(tenantDir);
            String storageKey = businessId + "/" + documentId + safeExtension;
            Path target = baseDir.resolve(storageKey).normalize();
            if (!target.startsWith(tenantDir)) {
                throw new SecurityException("Path traversal detected");
            }
            Files.write(target, content, StandardOpenOption.CREATE_NEW);
            return storageKey;
        } catch (IOException e) {
            throw new IllegalStateException("Failed to store uploaded document", e);
        }
    }

    public Path resolvePath(String storageKey) {
        Path resolved = baseDir.resolve(storageKey).normalize();
        if (!resolved.startsWith(baseDir)) {
            throw new SecurityException("Invalid storage key");
        }
        return resolved;
    }

    public void delete(String storageKey) {
        try {
            Path target = resolvePath(storageKey);
            Files.deleteIfExists(target);
        } catch (IOException ignored) {
        }
    }

    public String getBaseDir() {
        return baseDir.toString();
    }
}
