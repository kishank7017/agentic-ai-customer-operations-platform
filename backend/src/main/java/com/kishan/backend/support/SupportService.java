package com.kishan.backend.support;


import com.kishan.backend.auth.BusinessMemberRepository;
import com.kishan.backend.auth.TenantAccessService;
import com.kishan.backend.auth.User;
import com.kishan.backend.auth.UserRepository;
import com.kishan.backend.business.Business;
import com.kishan.backend.business.BusinessRepository;
import com.kishan.backend.common.ResourceNotFoundException;
import com.kishan.backend.customer.Customer;
import com.kishan.backend.customer.CustomerRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class SupportService {

    private final SupportTicketRepository ticketRepository;
    private final BusinessRepository businessRepository;
    private final CustomerRepository customerRepository;
    private final UserRepository userRepository;
    private final BusinessMemberRepository businessMemberRepository;
    private final TenantAccessService tenantAccessService;

    @Transactional
    public SupportDtos.TicketResponse createTicket(SupportDtos.CreateTicketRequest req) {
        tenantAccessService.requireMembership(req.businessId());

        Business business = businessRepository.findById(req.businessId())
                .orElseThrow(() -> new ResourceNotFoundException("Business not found"));

        Customer customer = customerRepository.findByIdAndBusinessId(req.customerId(), req.businessId())
                .orElseThrow(() -> new ResourceNotFoundException("Customer not found for this business"));

        SupportTicket ticket = SupportTicket.builder()
                .business(business)
                .customer(customer)
                .subject(req.subject().trim())
                .description(req.description().trim())
                .status(TicketStatus.OPEN)
                .priority(req.priority() != null ? req.priority() : TicketPriority.MEDIUM)
                .build();

        return SupportDtos.TicketResponse.from(ticketRepository.save(ticket));
    }

    @Transactional(readOnly = true)
    public List<SupportDtos.TicketResponse> listTickets(UUID businessId, UUID customerId) {
        tenantAccessService.requireMembership(businessId);

        List<SupportTicket> tickets = (customerId != null)
                ? ticketRepository.findByBusinessIdAndCustomerIdOrderByCreatedAtDesc(businessId, customerId)
                : ticketRepository.findByBusinessIdOrderByCreatedAtDesc(businessId);

        return tickets.stream().map(SupportDtos.TicketResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public SupportDtos.TicketResponse getTicket(UUID ticketId, UUID businessId) {
        tenantAccessService.requireMembership(businessId);
        SupportTicket ticket = ticketRepository.findByIdAndBusinessId(ticketId, businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Support ticket not found"));
        return SupportDtos.TicketResponse.from(ticket);
    }

    @Transactional
    public SupportDtos.TicketResponse updateTicket(UUID ticketId, SupportDtos.UpdateTicketRequest req) {
        tenantAccessService.requireMembership(req.businessId());

        SupportTicket ticket = ticketRepository.findByIdAndBusinessId(ticketId, req.businessId())
                .orElseThrow(() -> new ResourceNotFoundException("Support ticket not found"));

        if (req.status() != null) {
            ticket.setStatus(req.status());
        }
        if (req.priority() != null) {
            ticket.setPriority(req.priority());
        }
        if (req.resolutionNotes() != null) {
            ticket.setResolutionNotes(req.resolutionNotes());
        }
        if (req.assignedToUserId() != null) {
            boolean isMember = businessMemberRepository.existsByBusinessIdAndUserId(
                    req.businessId(), req.assignedToUserId());
            if (!isMember) {
                throw new IllegalArgumentException("Assigned user is not a member of this business");
            }
            User assignee = userRepository.findById(req.assignedToUserId())
                    .orElseThrow(() -> new ResourceNotFoundException("Assigned user not found"));
            ticket.setAssignedTo(assignee);
        }

        return SupportDtos.TicketResponse.from(ticketRepository.save(ticket));
    }
}