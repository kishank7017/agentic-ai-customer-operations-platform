package com.kishan.backend.audit;

import com.kishan.backend.auth.Role;
import com.kishan.backend.auth.TenantAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AuditService {

    private final AuditLogRepository auditLogRepository;
    private final TenantAccessService tenantAccessService;

    /**
     * Uses REQUIRES_NEW so the audit record is still committed even if
     * the caller's main transaction rolls back on failure.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(UUID businessId,
                       ActorType actorType,
                       UUID actorId,
                       String action,
                       String resourceType,
                       UUID resourceId,
                       AuditResult result,
                       String details) {

        AuditLog log = AuditLog.builder()
                .businessId(businessId)
                .actorType(actorType)
                .actorId(actorId)
                .action(action)
                .resourceType(resourceType)
                .resourceId(resourceId)
                .result(result)
                .details(details)
                .build();

        auditLogRepository.save(log);
    }

    @Transactional(readOnly = true)
    public List<AuditDtos.AuditLogResponse> getAuditLogs(UUID businessId, String action) {
        // Only OWNER or ADMIN should view security/business audit logs
        tenantAccessService.requireRole(businessId, Role.OWNER, Role.ADMIN);

        List<AuditLog> logs = (action != null && !action.isBlank())
                ? auditLogRepository.findTop100ByBusinessIdAndActionOrderByCreatedAtDesc(businessId, action.trim())
                : auditLogRepository.findTop100ByBusinessIdOrderByCreatedAtDesc(businessId);

        return logs.stream().map(AuditDtos.AuditLogResponse::from).toList();
    }
}