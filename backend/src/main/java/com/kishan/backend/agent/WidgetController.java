package com.kishan.backend.agent;

import com.kishan.backend.business.BusinessSettings;
import com.kishan.backend.business.BusinessSettingsRepository;
import com.kishan.backend.common.ResourceNotFoundException;
import com.kishan.backend.conversation.*;
import com.kishan.backend.customer.Customer;
import com.kishan.backend.customer.CustomerRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Public embeddable website widget API.
 * SECURITY: `publicId` is ONLY a routing identifier (never an authorization credential).
 * It never grants access to other tenants' data, dashboard operations, or unowned conversations.
 */
@RestController
@RequestMapping("/api/public/v1/widget/{publicId}")
@RequiredArgsConstructor
public class WidgetController {

    private final BusinessSettingsRepository settingsRepository;
    private final CustomerRepository customerRepository;
    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;
    private final AgentApprovalRepository approvalRepository;
    private final AgentOrchestrationService orchestrationService;

    public record StartSessionRequest(
            @NotBlank @Size(max = 120) String fullName,
            @NotBlank @Email @Size(max = 255) String email,
            @Size(max = 50) String phone
    ) {}

    public record SendWidgetMessageRequest(
            @NotNull UUID conversationId,
            @NotNull UUID customerId,
            @NotBlank @Size(max = 4000) String message
    ) {}

    public record WidgetApprovalRequest(
            @NotNull UUID conversationId,
            @NotNull UUID customerId,
            boolean approved,
            String note
    ) {}

    @GetMapping("/config")
    @Transactional(readOnly = true)
    public ResponseEntity<Map<String, Object>> getConfig(@PathVariable UUID publicId) {
        BusinessSettings settings = findSettings(publicId);
        return ResponseEntity.ok(Map.of(
                "publicId", settings.getPublicId().toString(),
                "businessName", settings.getBusiness().getName(),
                "botName", settings.getBotName(),
                "welcomeMessage", settings.getWelcomeMessage() != null
                        ? settings.getWelcomeMessage()
                        : "Welcome! How can I help you today?",
                "aiEnabled", settings.isAiEnabled(),
                "currency", settings.getCurrency()
        ));
    }

    @PostMapping("/sessions")
    @Transactional
    public ResponseEntity<Map<String, Object>> startSession(
            @PathVariable UUID publicId,
            @Valid @RequestBody StartSessionRequest req) {
        BusinessSettings settings = findSettings(publicId);
        UUID businessId = settings.getBusiness().getId();
        String email = req.email().trim().toLowerCase();

        Customer customer = customerRepository.findByEmailAndBusinessId(email, businessId)
                .orElseGet(() -> customerRepository.save(Customer.builder()
                        .business(settings.getBusiness())
                        .fullName(req.fullName().trim())
                        .email(email)
                        .phone(req.phone())
                        .build()));

        Conversation conversation = conversationRepository.save(Conversation.builder()
                .business(settings.getBusiness())
                .customer(customer)
                .status(ConversationStatus.OPEN)
                .channel("WIDGET")
                .build());

        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
                "conversationId", conversation.getId().toString(),
                "customerId", customer.getId().toString(),
                "botName", settings.getBotName(),
                "welcomeMessage", settings.getWelcomeMessage() != null
                        ? settings.getWelcomeMessage() : "Welcome! How can I help you today?"
        ));
    }

    @PostMapping("/messages")
    public ResponseEntity<Map<String, Object>> sendMessage(
            @PathVariable UUID publicId,
            @Valid @RequestBody SendWidgetMessageRequest req) {
        BusinessSettings settings = findSettings(publicId);
        UUID businessId = settings.getBusiness().getId();

        // Ownership verification: conversation must belong to both business AND customer
        Conversation conversation = conversationRepository.findByIdAndBusinessId(req.conversationId(), businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Conversation not found"));
        if (!conversation.getCustomer().getId().equals(req.customerId())) {
            throw new AccessDeniedException("Customer does not own this conversation");
        }

        return ResponseEntity.ok(
                orchestrationService.processCustomerMessage(businessId, req.conversationId(), req.message())
        );
    }

    @GetMapping("/sessions/{conversationId}/messages")
    @Transactional(readOnly = true)
    public ResponseEntity<List<ConversationDtos.MessageResponse>> getMessages(
            @PathVariable UUID publicId,
            @PathVariable UUID conversationId,
            @RequestParam UUID customerId) {
        BusinessSettings settings = findSettings(publicId);
        UUID businessId = settings.getBusiness().getId();

        Conversation conversation = conversationRepository.findByIdAndBusinessId(conversationId, businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Conversation not found"));
        if (!conversation.getCustomer().getId().equals(customerId)) {
            throw new AccessDeniedException("Customer does not own this conversation");
        }

        return ResponseEntity.ok(
                messageRepository.findByConversationIdAndBusinessIdOrderByCreatedAtAsc(conversationId, businessId)
                        .stream().map(ConversationDtos.MessageResponse::from).toList()
        );
    }

    @PostMapping("/approvals/{approvalId}/decide")
    public ResponseEntity<Map<String, Object>> decideApproval(
            @PathVariable UUID publicId,
            @PathVariable UUID approvalId,
            @Valid @RequestBody WidgetApprovalRequest req) {
        BusinessSettings settings = findSettings(publicId);
        UUID businessId = settings.getBusiness().getId();

        AgentApproval approval = approvalRepository.findByIdAndBusinessId(approvalId, businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Approval not found"));
        if (approval.getCustomer() == null || !approval.getCustomer().getId().equals(req.customerId())
                || approval.getConversation() == null || !approval.getConversation().getId().equals(req.conversationId())) {
            throw new AccessDeniedException("Customer does not own this approval request");
        }

        return ResponseEntity.ok(orchestrationService.decideApproval(
                businessId, approvalId, req.approved(), req.note(), null, req.customerId()
        ));
    }

    private BusinessSettings findSettings(UUID publicId) {
        return settingsRepository.findByPublicId(publicId)
                .orElseThrow(() -> new ResourceNotFoundException("Widget not found for the given public business ID"));
    }
}
