package com.kishan.backend.audit;



import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/audit-logs")
@RequiredArgsConstructor
public class AuditController {

    private final AuditService auditService;

    @GetMapping
    public ResponseEntity<List<AuditDtos.AuditLogResponse>> getAuditLogs(
            @RequestParam UUID businessId,
            @RequestParam(required = false) String action) {
        return ResponseEntity.ok(auditService.getAuditLogs(businessId, action));
    }
}
