package com.kishan.backend.conversation;


import com.kishan.backend.auth.TenantAccessService;
import com.kishan.backend.business.Business;
import com.kishan.backend.business.BusinessRepository;
import com.kishan.backend.common.ResourceNotFoundException;
import com.kishan.backend.customer.Customer;
import com.kishan.backend.customer.CustomerRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ConversationService {

    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;
    private final BusinessRepository businessRepository;
    private final CustomerRepository customerRepository;
    private final TenantAccessService tenantAccessService;

    @Transactional
    public ConversationDtos.ConversationResponse startConversation(ConversationDtos.CreateConversationRequest req) {
        tenantAccessService.requireMembership(req.businessId());

        Business business = businessRepository.findById(req.businessId())
                .orElseThrow(() -> new ResourceNotFoundException("Business not found"));

        Customer customer = customerRepository.findByIdAndBusinessId(req.customerId(), req.businessId())
                .orElseThrow(() -> new ResourceNotFoundException("Customer not found for this business"));

        Conversation conversation = Conversation.builder()
                .business(business)
                .customer(customer)
                .status(ConversationStatus.OPEN)
                .build();

        return ConversationDtos.ConversationResponse.from(conversationRepository.save(conversation));
    }

    @Transactional(readOnly = true)
    public List<ConversationDtos.ConversationResponse> listConversations(UUID businessId, UUID customerId) {
        tenantAccessService.requireMembership(businessId);

        List<Conversation> list = (customerId != null)
                ? conversationRepository.findByBusinessIdAndCustomerIdOrderByUpdatedAtDesc(businessId, customerId)
                : conversationRepository.findByBusinessIdOrderByUpdatedAtDesc(businessId);

        return list.stream().map(ConversationDtos.ConversationResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public ConversationDtos.ConversationDetailResponse getConversationWithHistory(UUID conversationId, UUID businessId) {
        tenantAccessService.requireMembership(businessId);

        Conversation conversation = conversationRepository.findByIdAndBusinessId(conversationId, businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Conversation not found"));

        List<ConversationDtos.MessageResponse> messages = messageRepository
                .findByConversationIdAndBusinessIdOrderByCreatedAtAsc(conversationId, businessId)
                .stream()
                .map(ConversationDtos.MessageResponse::from)
                .toList();

        return new ConversationDtos.ConversationDetailResponse(
                ConversationDtos.ConversationResponse.from(conversation),
                messages
        );
    }

    @Transactional
    public ConversationDtos.MessageResponse addMessage(UUID conversationId, ConversationDtos.AddMessageRequest req) {
        tenantAccessService.requireMembership(req.businessId());

        Conversation conversation = conversationRepository.findByIdAndBusinessId(conversationId, req.businessId())
                .orElseThrow(() -> new ResourceNotFoundException("Conversation not found"));

        if (conversation.getStatus() == ConversationStatus.CLOSED) {
            throw new IllegalArgumentException("Cannot add messages to a closed conversation");
        }

        UUID senderId = req.senderId();
        if (req.senderType() == SenderType.STAFF && senderId == null) {
            senderId = tenantAccessService.getCurrentUser().getId();
        } else if (req.senderType() == SenderType.CUSTOMER && senderId == null) {
            senderId = conversation.getCustomer().getId();
        }

        Message message = Message.builder()
                .conversation(conversation)
                .business(conversation.getBusiness())
                .senderType(req.senderType())
                .senderId(senderId)
                .content(req.content().trim())
                .build();

        conversation.setUpdatedAt(Instant.now());
        conversationRepository.save(conversation);

        return ConversationDtos.MessageResponse.from(messageRepository.save(message));
    }

    @Transactional
    public ConversationDtos.ConversationResponse updateStatus(UUID conversationId, ConversationDtos.UpdateStatusRequest req) {
        tenantAccessService.requireMembership(req.businessId());

        Conversation conversation = conversationRepository.findByIdAndBusinessId(conversationId, req.businessId())
                .orElseThrow(() -> new ResourceNotFoundException("Conversation not found"));

        conversation.setStatus(req.status());
        if (req.status() == ConversationStatus.HUMAN_TAKEOVER) {
            conversation.setAssignedStaff(tenantAccessService.getCurrentUser());
        }

        return ConversationDtos.ConversationResponse.from(conversationRepository.save(conversation));
    }
}