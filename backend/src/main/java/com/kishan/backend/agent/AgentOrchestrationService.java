package com.kishan.backend.agent;

import tools.jackson.databind.ObjectMapper;
import com.kishan.backend.audit.ActorType;
import com.kishan.backend.audit.AuditResult;
import com.kishan.backend.audit.AuditService;
import com.kishan.backend.business.BusinessSettings;
import com.kishan.backend.business.BusinessSettingsRepository;
import com.kishan.backend.common.RequestIdFilter;
import com.kishan.backend.common.ResourceNotFoundException;
import com.kishan.backend.common.ServiceUnavailableException;
import com.kishan.backend.conversation.*;
import com.kishan.backend.customer.Customer;
import lombok.RequiredArgsConstructor;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

/**
 * Coordinates conversation persistence, AI service execution, durable execution records,
 * and human-in-the-loop approval pause/resume.
 */
@Service
@RequiredArgsConstructor
public class AgentOrchestrationService {

    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;
    private final BusinessSettingsRepository settingsRepository;
    private final AgentExecutionRepository executionRepository;
    private final AgentApprovalRepository approvalRepository;
    private final AiServiceClient aiServiceClient;
    private final AuditService auditService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Transactional
    public Map<String, Object> processCustomerMessage(UUID businessId, UUID conversationId, String messageText) {
        Conversation conversation = conversationRepository.findByIdAndBusinessId(conversationId, businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Conversation not found"));

        if (conversation.getStatus() == ConversationStatus.CLOSED) {
            throw new IllegalArgumentException("Conversation is closed");
        }

        // Persist the customer message first so it is never lost even if AI fails
        Message customerMsg = messageRepository.save(Message.builder()
                .conversation(conversation)
                .business(conversation.getBusiness())
                .senderType(SenderType.CUSTOMER)
                .senderId(conversation.getCustomer().getId())
                .content(messageText.trim())
                .build());
        conversation.setUpdatedAt(Instant.now());
        conversationRepository.save(conversation);

        // If staff has taken over, do NOT auto-reply with AI
        if (conversation.getStatus() == ConversationStatus.HUMAN_TAKEOVER) {
            return Map.of(
                    "status", "HUMAN_TAKEOVER",
                    "customerMessageId", customerMsg.getId().toString(),
                    "reply", "A team member is currently handling your conversation and will respond shortly.",
                    "citations", List.of(),
                    "toolCalls", List.of(),
                    "pendingApproval", Map.of()
            );
        }

        BusinessSettings settings = settingsRepository.findByBusinessId(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business settings not found"));
        if (!settings.isAiEnabled()) {
            return Map.of(
                    "status", "AI_DISABLED",
                    "customerMessageId", customerMsg.getId().toString(),
                    "reply", "Automated assistance is currently paused. Our team will follow up shortly.",
                    "citations", List.of(),
                    "toolCalls", List.of(),
                    "pendingApproval", Map.of()
            );
        }

        // Load recent history for context
        List<Map<String, String>> history = messageRepository
                .findByConversationIdAndBusinessIdOrderByCreatedAtAsc(conversationId, businessId)
                .stream()
                .map(m -> Map.of(
                        "role", switch (m.getSenderType()) {
                            case CUSTOMER -> "user";
                            case AI -> "assistant";
                            case STAFF -> "staff";
                        },
                        "content", m.getContent()
                ))
                .toList();

        String requestId = Optional.ofNullable(MDC.get(RequestIdFilter.MDC_KEY))
                .orElse(UUID.randomUUID().toString());
        String executionId = "exec_" + UUID.randomUUID().toString().replace("-", "");

        Map<String, Object> payload = new HashMap<>();
        payload.put("execution_id", executionId);
        payload.put("request_id", requestId);
        payload.put("business_id", businessId.toString());
        payload.put("business_name", conversation.getBusiness().getName());
        payload.put("conversation_id", conversationId.toString());
        payload.put("customer_id", conversation.getCustomer().getId().toString());
        payload.put("customer_name", Optional.ofNullable(conversation.getCustomer().getFullName()).orElse("Guest"));
        payload.put("message", messageText.trim());
        payload.put("history", history);
        payload.put("summary", Optional.ofNullable(conversation.getSummary()).orElse(""));
        payload.put("llm_provider", settings.getLlmProvider());
        payload.put("llm_model", settings.getLlmModel());
        payload.put("temperature", settings.getTemperature().doubleValue());
        payload.put("bot_name", settings.getBotName());
        payload.put("bot_instructions", Optional.ofNullable(settings.getBotInstructions()).orElse(""));
        payload.put("require_booking_approval", settings.isRequireBookingApproval());
        payload.put("currency", settings.getCurrency());

        Map<String, Object> aiResp;
        try {
            aiResp = aiServiceClient.runChatTurn(payload);
        } catch (ServiceUnavailableException ex) {
            recordFallbackExecution(executionId, requestId, conversation, settings, ex.getMessage());
            String fallback = "I'm having trouble connecting to our assistant right now. I've saved your message and our team can assist you shortly.";
            Message aiMsg = messageRepository.save(Message.builder()
                    .conversation(conversation)
                    .business(conversation.getBusiness())
                    .senderType(SenderType.AI)
                    .content(fallback)
                    .build());
            return Map.of(
                    "executionId", executionId,
                    "status", "FALLBACK",
                    "aiMessageId", aiMsg.getId().toString(),
                    "reply", fallback,
                    "intent", "UNKNOWN",
                    "citations", List.of(),
                    "toolCalls", List.of()
            );
        }

        return persistAiResponse(conversation, executionId, requestId, settings, aiResp);
    }

    @Transactional
    public Map<String, Object> decideApproval(
            UUID businessId,
            UUID approvalId,
            boolean approved,
            String note,
            UUID decidedByUserId,
            UUID decidedByCustomerId) {

        AgentApproval approval = approvalRepository.findByIdAndBusinessId(approvalId, businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Approval request not found"));

        if (approval.getStatus() != ApprovalStatus.PENDING) {
            throw new IllegalArgumentException("Approval request is already " + approval.getStatus());
        }
        if (approval.getExpiresAt().isBefore(Instant.now())) {
            approval.setStatus(ApprovalStatus.EXPIRED);
            approvalRepository.save(approval);
            throw new IllegalArgumentException("Approval request has expired");
        }

        approval.setStatus(approved ? ApprovalStatus.APPROVED : ApprovalStatus.REJECTED);
        approval.setDecisionNote(note);
        if (decidedByUserId != null) {
            // Link via reference proxy
            var userRef = new com.kishan.backend.auth.User();
            userRef.setId(decidedByUserId);
            approval.setDecidedByUser(userRef);
        }
        if (decidedByCustomerId != null) {
            Customer customerRef = new Customer();
            customerRef.setId(decidedByCustomerId);
            approval.setDecidedByCustomer(customerRef);
        }
        approvalRepository.save(approval);

        Conversation conversation = approval.getConversation();
        BusinessSettings settings = settingsRepository.findByBusinessId(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business settings not found"));

        String requestId = Optional.ofNullable(MDC.get(RequestIdFilter.MDC_KEY))
                .orElse(UUID.randomUUID().toString());

        Map<String, Object> payload = new HashMap<>();
        payload.put("execution_id", approval.getExecutionId());
        payload.put("approval_id", approval.getId().toString());
        payload.put("request_id", requestId);
        payload.put("business_id", businessId.toString());
        payload.put("conversation_id", conversation != null ? conversation.getId().toString() : null);
        payload.put("customer_id", approval.getCustomer() != null ? approval.getCustomer().getId().toString() : null);
        payload.put("action_type", approval.getActionType());
        payload.put("payload_json", approval.getPayloadJson());
        payload.put("approved", approved);
        payload.put("decision_note", note != null ? note : "");
        payload.put("llm_provider", settings.getLlmProvider());
        payload.put("llm_model", settings.getLlmModel());

        Map<String, Object> aiResp = aiServiceClient.resumeApproval(payload);

        auditService.record(
                businessId,
                decidedByUserId != null ? ActorType.USER : ActorType.CUSTOMER,
                decidedByUserId != null ? decidedByUserId : decidedByCustomerId,
                approved ? "APPROVE_AGENT_ACTION" : "REJECT_AGENT_ACTION",
                "AGENT_APPROVAL",
                approval.getId(),
                AuditResult.SUCCESS,
                "Action=" + approval.getActionType() + ", execution=" + approval.getExecutionId()
        );

        if (conversation != null) {
            return persistAiResponse(conversation, approval.getExecutionId(), requestId, settings, aiResp);
        }
        return aiResp;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> persistAiResponse(
            Conversation conversation,
            String executionId,
            String requestId,
            BusinessSettings settings,
            Map<String, Object> aiResp) {

        String reply = String.valueOf(aiResp.getOrDefault("reply", "I'm sorry, I couldn't generate a response."));
        String intent = String.valueOf(aiResp.getOrDefault("intent", "KNOWLEDGE"));
        String statusStr = String.valueOf(aiResp.getOrDefault("status", "COMPLETED"));
        String provider = String.valueOf(aiResp.getOrDefault("provider", settings.getLlmProvider()));
        String model = String.valueOf(aiResp.getOrDefault("model", settings.getLlmModel()));
        int promptTokens = toInt(aiResp.get("prompt_tokens"));
        int completionTokens = toInt(aiResp.get("completion_tokens"));
        int totalTokens = toInt(aiResp.get("total_tokens"));
        int latencyMs = toInt(aiResp.get("latency_ms"));
        BigDecimal cost = toDecimal(aiResp.get("estimated_cost_usd"));
        String summary = aiResp.get("summary") != null ? String.valueOf(aiResp.get("summary")) : null;

        Object citationsObj = aiResp.getOrDefault("citations", List.of());
        Object toolCallsObj = aiResp.getOrDefault("tool_calls", List.of());

        String citationsJson = toJson(citationsObj);
        String toolCallsJson = toJson(toolCallsObj);

        Message aiMsg = messageRepository.save(Message.builder()
                .conversation(conversation)
                .business(conversation.getBusiness())
                .senderType(SenderType.AI)
                .content(reply)
                .build());

        conversation.setLastIntent(intent);
        conversation.setLatestExecutionId(executionId);
        if (summary != null && !summary.isBlank()) {
            conversation.setSummary(summary);
        }
        if ("ESCALATION".equalsIgnoreCase(intent) && "COMPLETED".equalsIgnoreCase(statusStr)) {
            conversation.setStatus(ConversationStatus.ESCALATED);
        }
        conversation.setUpdatedAt(Instant.now());
        conversationRepository.save(conversation);

        ExecutionStatus execStatus = switch (statusStr.toUpperCase()) {
            case "PAUSED_APPROVAL" -> ExecutionStatus.PAUSED_APPROVAL;
            case "FAILED" -> ExecutionStatus.FAILED;
            case "INTERRUPTED" -> ExecutionStatus.INTERRUPTED;
            default -> ExecutionStatus.COMPLETED;
        };

        AgentExecution exec = executionRepository.findByExecutionId(executionId)
                .orElseGet(() -> AgentExecution.builder()
                        .executionId(executionId)
                        .requestId(requestId)
                        .business(conversation.getBusiness())
                        .conversation(conversation)
                        .customer(conversation.getCustomer())
                        .build());

        exec.setIntent(intent);
        exec.setStatus(execStatus);
        exec.setProvider(provider);
        exec.setModel(model);
        exec.setPromptTokens(exec.getPromptTokens() + promptTokens);
        exec.setCompletionTokens(exec.getCompletionTokens() + completionTokens);
        exec.setTotalTokens(exec.getTotalTokens() + totalTokens);
        exec.setEstimatedCostUsd(exec.getEstimatedCostUsd().add(cost));
        exec.setLatencyMs(latencyMs);
        exec.setToolCallsJson(toolCallsJson);
        exec.setCitationsJson(citationsJson);
        exec.setErrorReason(aiResp.get("error_reason") != null ? String.valueOf(aiResp.get("error_reason")) : null);
        executionRepository.save(exec);

        Map<String, Object> pendingApprovalResp = new HashMap<>();
        if (aiResp.get("pending_approval") instanceof Map<?, ?> pa && !pa.isEmpty()) {
            String actionType = String.valueOf(pa.get("action_type"));
            String approvalSummary = String.valueOf(pa.get("summary"));
            String payloadJson = toJson(pa.get("payload"));

            AgentApproval approval = approvalRepository.save(AgentApproval.builder()
                    .executionId(executionId)
                    .business(conversation.getBusiness())
                    .conversation(conversation)
                    .customer(conversation.getCustomer())
                    .actionType(actionType)
                    .summary(approvalSummary)
                    .payloadJson(payloadJson)
                    .status(ApprovalStatus.PENDING)
                    .expiresAt(Instant.now().plusSeconds(1800))
                    .build());

            pendingApprovalResp.put("id", approval.getId().toString());
            pendingApprovalResp.put("executionId", approval.getExecutionId());
            pendingApprovalResp.put("actionType", approval.getActionType());
            pendingApprovalResp.put("summary", approval.getSummary());
            pendingApprovalResp.put("status", approval.getStatus().name());
            pendingApprovalResp.put("payload", pa.get("payload"));
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("executionId", executionId);
        result.put("aiMessageId", aiMsg.getId().toString());
        result.put("reply", reply);
        result.put("intent", intent);
        result.put("status", execStatus.name());
        result.put("conversationStatus", conversation.getStatus().name());
        result.put("provider", provider);
        result.put("model", model);
        result.put("totalTokens", totalTokens);
        result.put("latencyMs", latencyMs);
        result.put("estimatedCostUsd", cost);
        result.put("citations", citationsObj);
        result.put("toolCalls", toolCallsObj);
        if (!pendingApprovalResp.isEmpty()) {
            result.put("pendingApproval", pendingApprovalResp);
        }
        return result;
    }

    private void recordFallbackExecution(
            String executionId, String requestId, Conversation conversation,
            BusinessSettings settings, String errorReason) {
        executionRepository.save(AgentExecution.builder()
                .executionId(executionId)
                .requestId(requestId)
                .business(conversation.getBusiness())
                .conversation(conversation)
                .customer(conversation.getCustomer())
                .intent("UNKNOWN")
                .status(ExecutionStatus.FAILED)
                .provider(settings.getLlmProvider())
                .model(settings.getLlmModel())
                .errorReason(errorReason)
                .build());
    }

    private int toInt(Object o) {
        return o instanceof Number n ? n.intValue() : 0;
    }

    private BigDecimal toDecimal(Object o) {
        if (o instanceof Number n) return BigDecimal.valueOf(n.doubleValue());
        if (o instanceof String s) {
            try { return new BigDecimal(s); } catch (Exception ignored) {}
        }
        return BigDecimal.ZERO;
    }

    private String toJson(Object o) {
        try {
            return objectMapper.writeValueAsString(o == null ? List.of() : o);
        } catch (Exception e) {
            return "[]";
        }
    }
}
