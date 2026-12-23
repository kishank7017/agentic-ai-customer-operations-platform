package com.kishan.backend.agent;

import com.kishan.backend.auth.TenantAccessService;
import com.kishan.backend.booking.BookingRepository;
import com.kishan.backend.booking.BookingStatus;
import com.kishan.backend.conversation.ConversationRepository;
import com.kishan.backend.conversation.ConversationStatus;
import com.kishan.backend.knowledge.KnowledgeDocumentRepository;
import com.kishan.backend.support.SupportTicketRepository;
import com.kishan.backend.support.TicketStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

@RestController
@RequestMapping("/api/v1/analytics")
@RequiredArgsConstructor
public class AnalyticsController {

    private final ConversationRepository conversationRepository;
    private final BookingRepository bookingRepository;
    private final SupportTicketRepository ticketRepository;
    private final KnowledgeDocumentRepository documentRepository;
    private final AgentExecutionRepository executionRepository;
    private final AgentApprovalRepository approvalRepository;
    private final TenantAccessService tenantAccessService;

    @GetMapping("/overview")
    @Transactional(readOnly = true)
    public ResponseEntity<Map<String, Object>> overview(@RequestParam UUID businessId) {
        tenantAccessService.requireMembership(businessId);

        long totalConversations = conversationRepository.countByBusinessId(businessId);
        long resolvedConversations = conversationRepository.countByBusinessIdAndStatus(businessId, ConversationStatus.CLOSED);
        long escalatedConversations = conversationRepository.countByBusinessIdAndStatus(businessId, ConversationStatus.ESCALATED)
                + conversationRepository.countByBusinessIdAndStatus(businessId, ConversationStatus.HUMAN_TAKEOVER);
        long openConversations = conversationRepository.countByBusinessIdAndStatus(businessId, ConversationStatus.OPEN);

        long totalBookings = bookingRepository.countByBusinessId(businessId);
        long confirmedBookings = bookingRepository.countByBusinessIdAndStatus(businessId, BookingStatus.CONFIRMED);
        long cancelledBookings = bookingRepository.countByBusinessIdAndStatus(businessId, BookingStatus.CANCELLED);

        var tickets = ticketRepository.findByBusinessIdOrderByCreatedAtDesc(businessId);
        long openTickets = tickets.stream().filter(t -> t.getStatus() == TicketStatus.OPEN || t.getStatus() == TicketStatus.IN_PROGRESS).count();

        long totalDocuments = documentRepository.countByBusinessId(businessId);
        long pendingApprovals = approvalRepository.findByBusinessIdAndStatusOrderByCreatedAtDesc(businessId, ApprovalStatus.PENDING).size();

        List<AgentExecution> executions = executionRepository.findByBusinessIdOrderByCreatedAtDesc(businessId);
        long totalExecutions = executions.size();
        long failedExecutions = executions.stream().filter(e -> e.getStatus() == ExecutionStatus.FAILED).count();
        long totalTokens = executions.stream().mapToLong(AgentExecution::getTotalTokens).sum();
        BigDecimal totalCost = executions.stream()
                .map(AgentExecution::getEstimatedCostUsd)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        double avgLatencyMs = totalExecutions == 0 ? 0.0 :
                executions.stream().mapToInt(AgentExecution::getLatencyMs).average().orElse(0.0);
        double toolFailureRate = totalExecutions == 0 ? 0.0 :
                BigDecimal.valueOf((double) failedExecutions * 100.0 / totalExecutions)
                        .setScale(2, RoundingMode.HALF_UP).doubleValue();

        Map<String, Long> intentBreakdown = new LinkedHashMap<>();
        Map<String, Long> providerBreakdown = new LinkedHashMap<>();
        for (AgentExecution e : executions) {
            String intent = e.getIntent() != null ? e.getIntent() : "UNKNOWN";
            intentBreakdown.merge(intent, 1L, Long::sum);
            String provider = e.getProvider() != null ? e.getProvider() : "unknown";
            providerBreakdown.merge(provider, 1L, Long::sum);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("totalConversations", totalConversations);
        result.put("openConversations", openConversations);
        result.put("resolvedConversations", resolvedConversations);
        result.put("escalatedConversations", escalatedConversations);
        result.put("totalBookings", totalBookings);
        result.put("confirmedBookings", confirmedBookings);
        result.put("cancelledBookings", cancelledBookings);
        result.put("openTickets", openTickets);
        result.put("totalTickets", tickets.size());
        result.put("totalDocuments", totalDocuments);
        result.put("pendingApprovals", pendingApprovals);
        result.put("totalAgentExecutions", totalExecutions);
        result.put("failedAgentExecutions", failedExecutions);
        result.put("toolFailureRatePct", toolFailureRate);
        result.put("avgLatencyMs", Math.round(avgLatencyMs));
        result.put("totalTokensUsed", totalTokens);
        result.put("totalEstimatedCostUsd", totalCost.setScale(6, RoundingMode.HALF_UP));
        result.put("intentBreakdown", intentBreakdown);
        result.put("providerBreakdown", providerBreakdown);
        return ResponseEntity.ok(result);
    }
}
