package com.kishan.backend.business;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.UUID;

public class BusinessSettingsDtos {

    public record UpdateSettingsRequest(
            @Size(max = 1000) String welcomeMessage,
            @NotBlank @Size(max = 10) String currency,
            boolean aiEnabled,
            @NotBlank @Size(max = 120) String botName,
            @Size(max = 4000) String botInstructions,
            @NotBlank @Size(max = 40) String llmProvider,
            @NotBlank @Size(max = 100) String llmModel,
            @NotNull @DecimalMin("0.00") @DecimalMax("1.50") BigDecimal temperature,
            @Email @Size(max = 255) String escalationEmail,
            boolean requireBookingApproval
    ) {}

    public record SettingsResponse(
            UUID id,
            UUID businessId,
            UUID publicId,
            String welcomeMessage,
            String currency,
            boolean aiEnabled,
            String botName,
            String botInstructions,
            String llmProvider,
            String llmModel,
            BigDecimal temperature,
            String escalationEmail,
            boolean requireBookingApproval
    ) {
        public static SettingsResponse from(BusinessSettings s) {
            return new SettingsResponse(
                    s.getId(),
                    s.getBusiness().getId(),
                    s.getPublicId(),
                    s.getWelcomeMessage(),
                    s.getCurrency(),
                    s.isAiEnabled(),
                    s.getBotName(),
                    s.getBotInstructions(),
                    s.getLlmProvider(),
                    s.getLlmModel(),
                    s.getTemperature(),
                    s.getEscalationEmail(),
                    s.isRequireBookingApproval()
            );
        }
    }
}
