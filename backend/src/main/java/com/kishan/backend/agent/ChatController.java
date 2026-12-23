package com.kishan.backend.agent;

import com.kishan.backend.auth.TenantAccessService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class ChatController {

    private final AgentOrchestrationService orchestrationService;
    private final AgentExecutionRepository executionRepository;
    private final AgentApprovalRepository approvalRepository;
    private final TenantAccessService tenantAccessService;

    public record AiReplyRequest(@NotNull UUID businessId, @NotBlank String message) {}
    public record ApprovalDecisionRequest(@NotNull UUID businessId, boolean approved, String note) {}

    public record ExecutionResponse(
            UUID id,
            String executionId,
            String requestId,
            UUID conversationId,
            String intent,
            ExecutionStatus status,
            String provider,
            String model,
            int promptTokens,
            int completionTokens,
            int totalTokens,
            BigDecimal estimatedCostUsd,
            int latencyMs,
            String toolCallsJson,
            String citationsJson,
            String errorReason,
            Instant createdAt
    ) {
        static ExecutionResponse from(AgentExecution e) {
            return new ExecutionResponse(
                    e.getId(), e.getExecutionId(), e.getRequestId(),
                    e.getConversation() != null ? e.getConversation().getId() : null,
                    e.getIntent(), e.getStatus(), e.getProvider(), e.getModel(),
                    e.getPromptTokens(), e.getCompletionTokens(), e.getTotalTokens(),
                    e.getEstimatedCostUsd(), e.getLatencyMs(),
                    e.getToolCallsJson(), e.getCitationsJson(), e.getErrorReason(),
                    e.getCreatedAt()
            );
        }
    }

    public record ApprovalResponse(
            UUID id,
            String executionId,
            UUID conversationId,
            UUID customerId,
            String actionType,
            String summary,
            String payloadJson,
            ApprovalStatus status,
            String decisionNote,
            Instant expiresAt,
            Instant createdAt
    ) {
        static ApprovalResponse from(AgentApproval a) {
            return new ApprovalResponse(
                    a.getId(), a.getExecutionId(),
                    a.getConversation() != null ? a.getConversation().getId() : null,
                    a.getCustomer() != null ? a.getCustomer().getId() : null,
                    a.getActionType(), a.getSummary(), a.getPayloadJson(),
                    a.getStatus(), a.getDecisionNote(), a.getExpiresAt(), a.getCreatedAt()
            );
        }
    }

    @PostMapping("/conversations/{conversationId}/ai-reply")
    public ResponseEntity<Map<String, Object>> aiReply(
            @PathVariable UUID conversationId,
            @Valid @RequestBody AiReplyRequest req) {
        tenantAccessService.requireMembership(req.businessId());
        return ResponseEntity.ok(
                orchestrationService.processCustomerMessage(req.businessId(), conversationId, req.message())
        );
    }

    @GetMapping("/conversations/{conversationId}/executions")
    @Transactional(readOnly = true)
    public ResponseEntity<List<ExecutionResponse>> listExecutions(
            @PathVariable UUID conversationId,
            @RequestParam UUID businessId) {
        tenantAccessService.requireMembership(businessId);
        return ResponseEntity.ok(
                executionRepository.findByConversationIdAndBusinessIdOrderByCreatedAtDesc(conversationId, businessId)
                        .stream().map(ExecutionResponse::from).toList()
        );
    }

    @GetMapping("/approvals")
    @Transactional(readOnly = true)
    public ResponseEntity<List<ApprovalResponse>> listApprovals(
            @RequestParam UUID businessId,
            @RequestParam(required = false) ApprovalStatus status) {
        tenantAccessService.requireMembership(businessId);
        List<AgentApproval> approvals = status != null
                ? approvalRepository.findByBusinessIdAndStatusOrderByCreatedAtDesc(businessId, status)
                : approvalRepository.findByBusinessIdOrderByCreatedAtDesc(businessId);
        return ResponseEntity.ok(approvals.stream().map(ApprovalResponse::from).toList());
    }

    @PostMapping("/approvals/{approvalId}/decide")
    public ResponseEntity<Map<String, Object>> decideApproval(
            @PathVariable UUID approvalId,
            @Valid @RequestBody ApprovalDecisionRequest req) {
        tenantAccessService.requireMembership(req.businessId());
        UUID userId = tenantAccessService.getCurrentUser().getId();
        return ResponseEntity.ok(orchestrationService.decideApproval(
                req.businessId(), approvalId, req.approved(), req.note(), userId, null
        ));
    }
}
