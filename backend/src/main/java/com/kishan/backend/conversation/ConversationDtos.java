package com.kishan.backend.conversation;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public class ConversationDtos {

    public record CreateConversationRequest(
            @NotNull UUID businessId,
            @NotNull UUID customerId
    ) {}

    public record AddMessageRequest(
            @NotNull UUID businessId,
            @NotNull SenderType senderType,
            UUID senderId,
            @NotBlank String content
    ) {}

    public record UpdateStatusRequest(
            @NotNull UUID businessId,
            @NotNull ConversationStatus status
    ) {}

    public record MessageResponse(
            UUID id,
            UUID conversationId,
            SenderType senderType,
            UUID senderId,
            String content,
            Instant createdAt
    ) {
        public static MessageResponse from(Message m) {
            return new MessageResponse(
                    m.getId(), m.getConversation().getId(),
                    m.getSenderType(), m.getSenderId(),
                    m.getContent(), m.getCreatedAt()
            );
        }
    }

    public record ConversationResponse(
            UUID id,
            UUID businessId,
            UUID customerId,
            String customerName,
            ConversationStatus status,
            UUID assignedStaffId,
            String summary,
            String lastIntent,
            String channel,
            String latestExecutionId,
            Instant createdAt,
            Instant updatedAt
    ) {
        public static ConversationResponse from(Conversation c) {
            return new ConversationResponse(
                    c.getId(), c.getBusiness().getId(), c.getCustomer().getId(),
                    c.getCustomer().getFullName(),
                    c.getStatus(),
                    c.getAssignedStaff() != null ? c.getAssignedStaff().getId() : null,
                    c.getSummary(),
                    c.getLastIntent(),
                    c.getChannel(),
                    c.getLatestExecutionId(),
                    c.getCreatedAt(), c.getUpdatedAt()
            );
        }
    }

    public record ConversationDetailResponse(
            ConversationResponse conversation,
            List<MessageResponse> messages
    ) {}
}
