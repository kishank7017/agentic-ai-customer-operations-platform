package com.kishan.backend.knowledge;

import com.kishan.backend.agent.AiServiceClient;
import com.kishan.backend.auth.TenantAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/businesses/{businessId}/documents")
@RequiredArgsConstructor
public class KnowledgeController {

    private final KnowledgeService knowledgeService;
    private final TenantAccessService tenantAccessService;
    private final AiServiceClient aiServiceClient;

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<KnowledgeService.DocumentResponse> upload(
            @PathVariable UUID businessId,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "chunkingStrategy", defaultValue = "recursive") String chunkingStrategy) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(knowledgeService.uploadDocument(businessId, file, chunkingStrategy));
    }

    @GetMapping
    public ResponseEntity<List<KnowledgeService.DocumentResponse>> list(@PathVariable UUID businessId) {
        return ResponseEntity.ok(knowledgeService.listDocuments(businessId));
    }

    @GetMapping("/{documentId}")
    public ResponseEntity<KnowledgeService.DocumentResponse> get(
            @PathVariable UUID businessId,
            @PathVariable UUID documentId) {
        return ResponseEntity.ok(knowledgeService.getDocument(businessId, documentId));
    }

    @PostMapping("/{documentId}/reingest")
    public ResponseEntity<KnowledgeService.DocumentResponse> reingest(
            @PathVariable UUID businessId,
            @PathVariable UUID documentId) {
        return ResponseEntity.ok(knowledgeService.reingestDocument(businessId, documentId));
    }

    @DeleteMapping("/{documentId}")
    public ResponseEntity<Void> delete(
            @PathVariable UUID businessId,
            @PathVariable UUID documentId) {
        knowledgeService.deleteDocument(businessId, documentId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/search")
    public ResponseEntity<Map<String, Object>> search(
            @PathVariable UUID businessId,
            @RequestBody Map<String, Object> body) {
        tenantAccessService.requireMembership(businessId);
        String query = String.valueOf(body.getOrDefault("query", ""));
        int topK = body.get("topK") instanceof Number n ? n.intValue() : 5;
        return ResponseEntity.ok(aiServiceClient.searchKnowledge(businessId, query, topK));
    }
}
