package com.kishan.backend.conversation;



import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/conversations")
@RequiredArgsConstructor
public class ConversationController {

    private final ConversationService conversationService;

    @PostMapping
    public ResponseEntity<ConversationDtos.ConversationResponse> startConversation(
            @Valid @RequestBody ConversationDtos.CreateConversationRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(conversationService.startConversation(request));
    }

    @GetMapping
    public ResponseEntity<List<ConversationDtos.ConversationResponse>> listConversations(
            @RequestParam UUID businessId,
            @RequestParam(required = false) UUID customerId) {
        return ResponseEntity.ok(conversationService.listConversations(businessId, customerId));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ConversationDtos.ConversationDetailResponse> getConversation(
            @PathVariable UUID id,
            @RequestParam UUID businessId) {
        return ResponseEntity.ok(conversationService.getConversationWithHistory(id, businessId));
    }

    @PostMapping("/{id}/messages")
    public ResponseEntity<ConversationDtos.MessageResponse> addMessage(
            @PathVariable UUID id,
            @Valid @RequestBody ConversationDtos.AddMessageRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(conversationService.addMessage(id, request));
    }

    @PatchMapping("/{id}/status")
    public ResponseEntity<ConversationDtos.ConversationResponse> updateStatus(
            @PathVariable UUID id,
            @Valid @RequestBody ConversationDtos.UpdateStatusRequest request) {
        return ResponseEntity.ok(conversationService.updateStatus(id, request));
    }
}