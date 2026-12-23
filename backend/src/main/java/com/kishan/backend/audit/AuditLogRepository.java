package com.kishan.backend.audit;



import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;

public interface AuditLogRepository extends JpaRepository<AuditLog, UUID> {
    List<AuditLog> findTop100ByBusinessIdOrderByCreatedAtDesc(UUID businessId);
    List<AuditLog> findTop100ByBusinessIdAndActionOrderByCreatedAtDesc(UUID businessId, String action);
}