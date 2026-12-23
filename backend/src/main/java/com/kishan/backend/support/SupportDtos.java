package com.kishan.backend.support;



import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

public class SupportDtos {

    public record CreateTicketRequest(
            @NotNull UUID businessId,
            @NotNull UUID customerId,
            @NotBlank @Size(max = 255) String subject,
            @NotBlank String description,
            TicketPriority priority
    ) {}

    public record UpdateTicketRequest(
            @NotNull UUID businessId,
            TicketStatus status,
            TicketPriority priority,
            UUID assignedToUserId,
            String resolutionNotes
    ) {}

    public record TicketResponse(
            UUID id,
            UUID businessId,
            UUID customerId,
            UUID assignedToUserId,
            String subject,
            String description,
            TicketStatus status,
            TicketPriority priority,
            String resolutionNotes,
            Instant createdAt,
            Instant updatedAt
    ) {
        public static TicketResponse from(SupportTicket t) {
            return new TicketResponse(
                    t.getId(),
                    t.getBusiness().getId(),
                    t.getCustomer().getId(),
                    t.getAssignedTo() != null ? t.getAssignedTo().getId() : null,
                    t.getSubject(),
                    t.getDescription(),
                    t.getStatus(),
                    t.getPriority(),
                    t.getResolutionNotes(),
                    t.getCreatedAt(),
                    t.getUpdatedAt()
            );
        }
    }
}