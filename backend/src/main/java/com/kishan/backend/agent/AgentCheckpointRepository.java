package com.kishan.backend.agent;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AgentCheckpointRepository extends JpaRepository<AgentCheckpoint, UUID> {
    Optional<AgentCheckpoint> findFirstByExecutionIdOrderByCreatedAtDesc(String executionId);
    List<AgentCheckpoint> findByExecutionIdOrderByCreatedAtAsc(String executionId);
}
