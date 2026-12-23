package com.kishan.backend.knowledge;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface KnowledgeDocumentRepository extends JpaRepository<KnowledgeDocument, UUID> {
    List<KnowledgeDocument> findByBusinessIdOrderByCreatedAtDesc(UUID businessId);
    Optional<KnowledgeDocument> findByIdAndBusinessId(UUID id, UUID businessId);
    long countByBusinessId(UUID businessId);
}
