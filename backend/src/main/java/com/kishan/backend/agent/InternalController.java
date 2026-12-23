package com.kishan.backend.agent;

import com.kishan.backend.audit.ActorType;
import com.kishan.backend.audit.AuditResult;
import com.kishan.backend.audit.AuditService;
import com.kishan.backend.booking.BookingDtos;
import com.kishan.backend.booking.BookingService;
import com.kishan.backend.business.Business;
import com.kishan.backend.business.BusinessRepository;
import com.kishan.backend.common.ResourceNotFoundException;
import com.kishan.backend.conversation.*;
import com.kishan.backend.customer.Customer;
import com.kishan.backend.customer.CustomerRepository;
import com.kishan.backend.support.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Internal-only API consumed by the Python FastAPI AI service.
 * Protected by InternalAuthFilter (HMAC-SHA256 signature + timestamp replay window).
 * Every operation re-validates tenant ownership in PostgreSQL; never trusts client IDs blindly.
 */
@RestController
@RequestMapping("/api/internal/v1")
@RequiredArgsConstructor
public class InternalController {

    private final BookingService bookingService;
    private final SupportTicketRepository ticketRepository;
    private final CustomerRepository customerRepository;
    private final BusinessRepository businessRepository;
    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;
    private final AgentCheckpointRepository checkpointRepository;
    private final AuditService auditService;

    public record InternalCreateTicketRequest(
            @NotNull UUID businessId,
            @NotNull UUID customerId,
            @NotBlank String subject,
            @NotBlank String description,
            TicketPriority priority
    ) {}

    public record SaveCheckpointRequest(
            @NotBlank String executionId,
            @NotNull UUID businessId,
            UUID conversationId,
            @NotBlank String nodeName,
            @NotBlank String stateJson
    ) {}

    @PostMapping("/bookings/availability")
    public ResponseEntity<List<BookingDtos.AvailableRoomResponse>> availability(
            @Valid @RequestBody BookingDtos.AvailabilityRequest req) {
        return ResponseEntity.ok(bookingService.checkAvailabilityInternal(req));
    }

    @PostMapping("/bookings")
    public ResponseEntity<BookingDtos.BookingResponse> createBooking(
            @Valid @RequestBody BookingDtos.CreateBookingRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(bookingService.createBookingInternal(req, ActorType.AI_AGENT, req.customerId()));
    }

    @GetMapping("/bookings/{bookingId}")
    public ResponseEntity<BookingDtos.BookingResponse> getBooking(
            @PathVariable UUID bookingId,
            @RequestParam UUID businessId,
            @RequestParam UUID customerId) {
        return ResponseEntity.ok(bookingService.getBookingInternal(bookingId, businessId, customerId));
    }

    @PostMapping("/bookings/{bookingId}/cancel")
    public ResponseEntity<BookingDtos.BookingResponse> cancelBooking(
            @PathVariable UUID bookingId,
            @Valid @RequestBody BookingDtos.CancelBookingRequest req) {
        return ResponseEntity.ok(bookingService.cancelBookingInternal(bookingId, req, ActorType.AI_AGENT, req.customerId()));
    }

    @GetMapping("/customers/{customerId}")
    @Transactional(readOnly = true)
    public ResponseEntity<Map<String, Object>> lookupCustomer(
            @PathVariable UUID customerId,
            @RequestParam UUID businessId) {
        Customer c = customerRepository.findByIdAndBusinessId(customerId, businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer not found for this business"));
        return ResponseEntity.ok(Map.of(
                "id", c.getId().toString(),
                "businessId", c.getBusiness().getId().toString(),
                "fullName", c.getFullName() != null ? c.getFullName() : "",
                "email", c.getEmail() != null ? c.getEmail() : "",
                "phone", c.getPhone() != null ? c.getPhone() : ""
        ));
    }

    @PostMapping("/tickets")
    @Transactional
    public ResponseEntity<SupportDtos.TicketResponse> createTicket(
            @Valid @RequestBody InternalCreateTicketRequest req) {
        Business business = businessRepository.findById(req.businessId())
                .orElseThrow(() -> new ResourceNotFoundException("Business not found"));
        Customer customer = customerRepository.findByIdAndBusinessId(req.customerId(), req.businessId())
                .orElseThrow(() -> new ResourceNotFoundException("Customer not found for this business"));

        SupportTicket ticket = ticketRepository.save(SupportTicket.builder()
                .business(business)
                .customer(customer)
                .subject(req.subject().trim())
                .description(req.description().trim())
                .status(TicketStatus.OPEN)
                .priority(req.priority() != null ? req.priority() : TicketPriority.MEDIUM)
                .build());

        auditService.record(
                req.businessId(), ActorType.AI_AGENT, req.customerId(),
                "CREATE_TICKET", "SUPPORT_TICKET", ticket.getId(),
                AuditResult.SUCCESS, "Ticket created via AI agent: " + ticket.getSubject()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(SupportDtos.TicketResponse.from(ticket));
    }

    @GetMapping("/conversations/{conversationId}/messages")
    @Transactional(readOnly = true)
    public ResponseEntity<List<ConversationDtos.MessageResponse>> getConversationMessages(
            @PathVariable UUID conversationId,
            @RequestParam UUID businessId) {
        conversationRepository.findByIdAndBusinessId(conversationId, businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Conversation not found"));
        return ResponseEntity.ok(
                messageRepository.findByConversationIdAndBusinessIdOrderByCreatedAtAsc(conversationId, businessId)
                        .stream().map(ConversationDtos.MessageResponse::from).toList()
        );
    }

    @PostMapping("/checkpoints")
    @Transactional
    public ResponseEntity<Map<String, Object>> saveCheckpoint(@Valid @RequestBody SaveCheckpointRequest req) {
        Business business = businessRepository.findById(req.businessId())
                .orElseThrow(() -> new ResourceNotFoundException("Business not found"));
        Conversation conv = req.conversationId() != null
                ? conversationRepository.findByIdAndBusinessId(req.conversationId(), req.businessId()).orElse(null)
                : null;
        AgentCheckpoint saved = checkpointRepository.save(AgentCheckpoint.builder()
                .executionId(req.executionId())
                .business(business)
                .conversation(conv)
                .nodeName(req.nodeName())
                .stateJson(req.stateJson())
                .build());
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
                "id", saved.getId().toString(),
                "executionId", saved.getExecutionId(),
                "nodeName", saved.getNodeName()
        ));
    }

    @GetMapping("/checkpoints/{executionId}")
    @Transactional(readOnly = true)
    public ResponseEntity<Map<String, Object>> getLatestCheckpoint(
            @PathVariable String executionId,
            @RequestParam UUID businessId) {
        AgentCheckpoint cp = checkpointRepository.findFirstByExecutionIdOrderByCreatedAtDesc(executionId)
                .filter(c -> c.getBusiness().getId().equals(businessId))
                .orElseThrow(() -> new ResourceNotFoundException("Checkpoint not found"));
        return ResponseEntity.ok(Map.of(
                "id", cp.getId().toString(),
                "executionId", cp.getExecutionId(),
                "nodeName", cp.getNodeName(),
                "stateJson", cp.getStateJson()
        ));
    }
}
