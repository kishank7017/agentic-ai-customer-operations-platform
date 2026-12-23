package com.kishan.backend.business;

import com.kishan.backend.audit.ActorType;
import com.kishan.backend.audit.AuditResult;
import com.kishan.backend.audit.AuditService;
import com.kishan.backend.auth.Role;
import com.kishan.backend.auth.TenantAccessService;
import com.kishan.backend.common.ResourceNotFoundException;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/businesses/{businessId}/settings")
@RequiredArgsConstructor
public class BusinessSettingsController {

    private final BusinessSettingsRepository settingsRepository;
    private final TenantAccessService tenantAccessService;
    private final AuditService auditService;

    @GetMapping
    @Transactional(readOnly = true)
    public ResponseEntity<BusinessSettingsDtos.SettingsResponse> getSettings(@PathVariable UUID businessId) {
        tenantAccessService.requireMembership(businessId);
        BusinessSettings settings = settingsRepository.findByBusinessId(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business settings not found"));
        return ResponseEntity.ok(BusinessSettingsDtos.SettingsResponse.from(settings));
    }

    @PutMapping
    @Transactional
    public ResponseEntity<BusinessSettingsDtos.SettingsResponse> updateSettings(
            @PathVariable UUID businessId,
            @Valid @RequestBody BusinessSettingsDtos.UpdateSettingsRequest req) {
        tenantAccessService.requireRole(businessId, Role.OWNER, Role.ADMIN);
        BusinessSettings settings = settingsRepository.findByBusinessId(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business settings not found"));

        settings.setWelcomeMessage(req.welcomeMessage());
        settings.setCurrency(req.currency().trim().toUpperCase());
        settings.setAiEnabled(req.aiEnabled());
        settings.setBotName(req.botName().trim());
        settings.setBotInstructions(req.botInstructions());
        settings.setLlmProvider(req.llmProvider().trim().toLowerCase());
        settings.setLlmModel(req.llmModel().trim());
        settings.setTemperature(req.temperature());
        settings.setEscalationEmail(req.escalationEmail());
        settings.setRequireBookingApproval(req.requireBookingApproval());

        BusinessSettings saved = settingsRepository.save(settings);
        auditService.record(
                businessId,
                ActorType.USER,
                tenantAccessService.getCurrentUser().getId(),
                "UPDATE_SETTINGS",
                "BUSINESS_SETTINGS",
                saved.getId(),
                AuditResult.SUCCESS,
                "Updated chatbot and business settings (provider=" + saved.getLlmProvider() + ", aiEnabled=" + saved.isAiEnabled() + ")"
        );
        return ResponseEntity.ok(BusinessSettingsDtos.SettingsResponse.from(saved));
    }
}
