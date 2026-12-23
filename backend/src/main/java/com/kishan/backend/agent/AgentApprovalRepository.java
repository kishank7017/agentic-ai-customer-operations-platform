package com.kishan.backend.agent;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AgentApprovalRepository extends JpaRepository<AgentApproval, UUID> {
    List<AgentApproval> findByBusinessIdAndStatusOrderByCreatedAtDesc(UUID businessId, ApprovalStatus status);
    List<AgentApproval> findByBusinessIdOrderByCreatedAtDesc(UUID businessId);
    List<AgentApproval> findByConversationIdAndBusinessIdOrderByCreatedAtDesc(UUID conversationId, UUID businessId);
    Optional<AgentApproval> findByIdAndBusinessId(UUID id, UUID businessId);
}
