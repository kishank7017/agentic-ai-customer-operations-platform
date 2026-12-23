package com.kishan.backend.support;



import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tickets")
@RequiredArgsConstructor
public class SupportController {

    private final SupportService supportService;

    @PostMapping
    public ResponseEntity<SupportDtos.TicketResponse> createTicket(
            @Valid @RequestBody SupportDtos.CreateTicketRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(supportService.createTicket(request));
    }

    @GetMapping
    public ResponseEntity<List<SupportDtos.TicketResponse>> listTickets(
            @RequestParam UUID businessId,
            @RequestParam(required = false) UUID customerId) {
        return ResponseEntity.ok(supportService.listTickets(businessId, customerId));
    }

    @GetMapping("/{id}")
    public ResponseEntity<SupportDtos.TicketResponse> getTicket(
            @PathVariable UUID id,
            @RequestParam UUID businessId) {
        return ResponseEntity.ok(supportService.getTicket(id, businessId));
    }

    @PatchMapping("/{id}")
    public ResponseEntity<SupportDtos.TicketResponse> updateTicket(
            @PathVariable UUID id,
            @Valid @RequestBody SupportDtos.UpdateTicketRequest request) {
        return ResponseEntity.ok(supportService.updateTicket(id, request));
    }
}