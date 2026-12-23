package com.kishan.backend.knowledge;

import com.kishan.backend.agent.AiServiceClient;
import com.kishan.backend.audit.ActorType;
import com.kishan.backend.audit.AuditResult;
import com.kishan.backend.audit.AuditService;
import com.kishan.backend.auth.Role;
import com.kishan.backend.auth.TenantAccessService;
import com.kishan.backend.auth.User;
import com.kishan.backend.business.Business;
import com.kishan.backend.business.BusinessRepository;
import com.kishan.backend.common.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.*;

@Service
@RequiredArgsConstructor
public class KnowledgeService {

    private static final long MAX_FILE_SIZE_BYTES = 10L * 1024L * 1024L; // 10 MB
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of(".pdf", ".docx", ".txt");
    private static final Set<String> ALLOWED_STRATEGIES = Set.of("fixed", "recursive", "overlapping", "heading");

    private final KnowledgeDocumentRepository documentRepository;
    private final BusinessRepository businessRepository;
    private final TenantAccessService tenantAccessService;
    private final ObjectStorageService storageService;
    private final RedisJobPublisher redisJobPublisher;
    private final AiServiceClient aiServiceClient;
    private final AuditService auditService;

    public record DocumentResponse(
            UUID id,
            UUID businessId,
            String fileName,
            String contentType,
            long fileSizeBytes,
            String checksumSha256,
            DocumentStatus status,
            int chunkCount,
            String chunkingStrategy,
            String errorMessage,
            Instant createdAt,
            Instant updatedAt
    ) {
        public static DocumentResponse from(KnowledgeDocument d) {
            return new DocumentResponse(
                    d.getId(), d.getBusiness().getId(), d.getFileName(),
                    d.getContentType(), d.getFileSizeBytes(), d.getChecksumSha256(),
                    d.getStatus(), d.getChunkCount(), d.getChunkingStrategy(),
                    d.getErrorMessage(), d.getCreatedAt(), d.getUpdatedAt()
            );
        }
    }

    @Transactional
    public DocumentResponse uploadDocument(UUID businessId, MultipartFile file, String chunkingStrategy) {
        tenantAccessService.requireRole(businessId, Role.OWNER, Role.ADMIN);
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Uploaded file is empty");
        }
        if (file.getSize() > MAX_FILE_SIZE_BYTES) {
            throw new IllegalArgumentException("File exceeds maximum allowed size of 10MB");
        }

        String originalName = sanitizeFilename(file.getOriginalFilename());
        String ext = extractExtension(originalName);
        if (!ALLOWED_EXTENSIONS.contains(ext)) {
            throw new IllegalArgumentException("Unsupported file type. Allowed types: PDF, DOCX, TXT");
        }

        String strategy = (chunkingStrategy == null || chunkingStrategy.isBlank())
                ? "recursive" : chunkingStrategy.trim().toLowerCase();
        if (!ALLOWED_STRATEGIES.contains(strategy)) {
            throw new IllegalArgumentException("Invalid chunking strategy. Allowed: fixed, recursive, overlapping, heading");
        }

        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new IllegalArgumentException("Could not read uploaded file", e);
        }

        validateMagicBytes(ext, bytes);

        Business business = businessRepository.findById(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business not found"));
        User currentUser = tenantAccessService.getCurrentUser();
        UUID docId = UUID.randomUUID();
        String storageKey = storageService.store(businessId, docId, ext, bytes);
        String checksum = sha256Hex(bytes);

        String contentType = switch (ext) {
            case ".pdf" -> "application/pdf";
            case ".docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            default -> "text/plain";
        };

        KnowledgeDocument doc = KnowledgeDocument.builder()
                .business(business)
                .fileName(originalName)
                .contentType(contentType)
                .fileSizeBytes(bytes.length)
                .storageKey(storageKey)
                .checksumSha256(checksum)
                .status(DocumentStatus.PENDING)
                .chunkCount(0)
                .chunkingStrategy(strategy)
                .uploadedBy(currentUser)
                .build();

        KnowledgeDocument saved = documentRepository.save(doc);
        enqueueJobOrDirectIngest(saved, bytes);

        auditService.record(
                businessId, ActorType.USER, currentUser.getId(),
                "UPLOAD_DOCUMENT", "KNOWLEDGE_DOCUMENT", saved.getId(),
                AuditResult.SUCCESS,
                "Uploaded " + originalName + " (" + bytes.length + " bytes, strategy=" + strategy + ")"
        );
        return DocumentResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public List<DocumentResponse> listDocuments(UUID businessId) {
        tenantAccessService.requireMembership(businessId);
        return documentRepository.findByBusinessIdOrderByCreatedAtDesc(businessId)
                .stream()
                .map(DocumentResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public DocumentResponse getDocument(UUID businessId, UUID docId) {
        tenantAccessService.requireMembership(businessId);
        KnowledgeDocument doc = documentRepository.findByIdAndBusinessId(docId, businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Document not found"));
        return DocumentResponse.from(doc);
    }

    @Transactional
    public DocumentResponse reingestDocument(UUID businessId, UUID docId) {
        tenantAccessService.requireRole(businessId, Role.OWNER, Role.ADMIN);
        KnowledgeDocument doc = documentRepository.findByIdAndBusinessId(docId, businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Document not found"));
        doc.setStatus(DocumentStatus.PENDING);
        doc.setErrorMessage(null);
        KnowledgeDocument saved = documentRepository.save(doc);
        try {
            byte[] existing = java.nio.file.Files.readAllBytes(storageService.resolvePath(saved.getStorageKey()));
            enqueueJobOrDirectIngest(saved, existing);
        } catch (IOException e) {
            enqueueJob(saved);
        }
        return DocumentResponse.from(saved);
    }

    @Transactional
    public void deleteDocument(UUID businessId, UUID docId) {
        tenantAccessService.requireRole(businessId, Role.OWNER, Role.ADMIN);
        KnowledgeDocument doc = documentRepository.findByIdAndBusinessId(docId, businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Document not found"));
        storageService.delete(doc.getStorageKey());
        documentRepository.delete(doc);

        auditService.record(
                businessId, ActorType.USER, tenantAccessService.getCurrentUser().getId(),
                "DELETE_DOCUMENT", "KNOWLEDGE_DOCUMENT", docId,
                AuditResult.SUCCESS, "Deleted document " + doc.getFileName()
        );
    }

    private void enqueueJobOrDirectIngest(KnowledgeDocument doc, byte[] bytes) {
        if (enqueueJob(doc)) {
            return;
        }
        // Fallback for split free-tier deployments without Redis / shared disk (e.g., Render + Vercel + Neon)
        try {
            Map<String, Object> resp = aiServiceClient.ingestDocumentBase64(
                    doc.getId(), doc.getBusiness().getId(), doc.getFileName(),
                    doc.getContentType(), doc.getChunkingStrategy(), bytes
            );
            int chunkCount = resp.get("chunk_count") instanceof Number n ? n.intValue() : 0;
            doc.setStatus(DocumentStatus.COMPLETED);
            doc.setChunkCount(chunkCount);
            doc.setErrorMessage(null);
            documentRepository.save(doc);
        } catch (Exception ex) {
            doc.setErrorMessage("Queued (direct ingest unavailable: " + ex.getMessage() + ")");
            documentRepository.save(doc);
        }
    }

    private boolean enqueueJob(KnowledgeDocument doc) {
        String filePath = storageService.resolvePath(doc.getStorageKey()).toString().replace("\"", "\\\"");
        String fileName = doc.getFileName().replace("\"", "\\\"");
        String payload = String.format(
                "{\"document_id\":\"%s\",\"business_id\":\"%s\",\"file_name\":\"%s\",\"file_path\":\"%s\",\"content_type\":\"%s\",\"chunking_strategy\":\"%s\"}",
                doc.getId(), doc.getBusiness().getId(), fileName, filePath,
                doc.getContentType(), doc.getChunkingStrategy()
        );
        return redisJobPublisher.enqueueIngestionJob(payload);
    }

    static String sanitizeFilename(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Filename is required");
        }
        String base = raw.replace("\\", "/");
        int slash = base.lastIndexOf('/');
        if (slash >= 0) base = base.substring(slash + 1);
        base = base.replaceAll("[^a-zA-Z0-9._-]", "_");
        if (base.isBlank() || base.equals(".") || base.equals("..")) {
            throw new IllegalArgumentException("Invalid filename");
        }
        if (base.length() > 200) {
            int dot = base.lastIndexOf('.');
            String ext = dot > 0 ? base.substring(dot) : "";
            base = base.substring(0, 190) + ext;
        }
        return base;
    }

    private String extractExtension(String filename) {
        int dot = filename.lastIndexOf('.');
        return dot >= 0 ? filename.substring(dot).toLowerCase() : "";
    }

    /**
     * Validates file magic bytes to reject spoofed extensions / malicious executables disguised as documents.
     */
    static void validateMagicBytes(String ext, byte[] bytes) {
        if (bytes.length < 4) {
            if (!ext.equals(".txt")) {
                throw new IllegalArgumentException("Corrupted or invalid " + ext + " file");
            }
            return;
        }
        if (ext.equals(".pdf")) {
            String header = new String(bytes, 0, Math.min(5, bytes.length), StandardCharsets.US_ASCII);
            if (!header.startsWith("%PDF-")) {
                throw new IllegalArgumentException("Invalid PDF file signature");
            }
        } else if (ext.equals(".docx")) {
            // DOCX is a ZIP archive starting with PK\x03\x04
            if (!(bytes[0] == 0x50 && bytes[1] == 0x4B && (bytes[2] == 0x03 || bytes[2] == 0x05))) {
                throw new IllegalArgumentException("Invalid DOCX file signature");
            }
        } else if (ext.equals(".txt")) {
            // Reject null bytes indicative of disguised binaries
            int checkLen = Math.min(bytes.length, 4096);
            for (int i = 0; i < checkLen; i++) {
                if (bytes[i] == 0) {
                    throw new IllegalArgumentException("Binary content detected in TXT upload");
                }
            }
        }
    }

    private String sha256Hex(byte[] bytes) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(bytes);
            StringBuilder sb = new StringBuilder(64);
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
