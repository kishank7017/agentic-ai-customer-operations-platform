package com.kishan.backend.conversation;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ConversationRepository extends JpaRepository<Conversation, UUID> {
    List<Conversation> findByBusinessIdOrderByUpdatedAtDesc(UUID businessId);
    List<Conversation> findByBusinessIdAndCustomerIdOrderByUpdatedAtDesc(UUID businessId, UUID customerId);
    Optional<Conversation> findByIdAndBusinessId(UUID id, UUID businessId);
    long countByBusinessId(UUID businessId);
    long countByBusinessIdAndStatus(UUID businessId, ConversationStatus status);
}
