package com.kishan.backend.audit;



import java.time.Instant;
import java.util.UUID;

public class AuditDtos {

    public record AuditLogResponse(
            UUID id,
            UUID businessId,
            ActorType actorType,
            UUID actorId,
            String action,
            String resourceType,
            UUID resourceId,
            AuditResult result,
            String details,
            Instant createdAt
    ) {
        public static AuditLogResponse from(AuditLog log) {
            return new AuditLogResponse(
                    log.getId(), log.getBusinessId(), log.getActorType(), log.getActorId(),
                    log.getAction(), log.getResourceType(), log.getResourceId(),
                    log.getResult(), log.getDetails(), log.getCreatedAt()
            );
        }
    }
}
