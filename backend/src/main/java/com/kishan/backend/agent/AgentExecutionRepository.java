package com.kishan.backend.agent;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AgentExecutionRepository extends JpaRepository<AgentExecution, UUID> {
    Optional<AgentExecution> findByExecutionId(String executionId);
    List<AgentExecution> findByBusinessIdOrderByCreatedAtDesc(UUID businessId);
    List<AgentExecution> findByConversationIdAndBusinessIdOrderByCreatedAtDesc(UUID conversationId, UUID businessId);
}
