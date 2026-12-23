package com.kishan.backend.business;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "business_settings")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BusinessSettings {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "business_id", nullable = false, unique = true)
    private Business business;

    @Column(name = "public_id", nullable = false, unique = true)
    private UUID publicId;

    @Column(name = "welcome_message", columnDefinition = "TEXT")
    private String welcomeMessage;

    @Column(nullable = false, length = 10)
    @Builder.Default
    private String currency = "INR";

    @Column(name = "ai_enabled", nullable = false)
    @Builder.Default
    private boolean aiEnabled = true;

    @Column(name = "bot_name", nullable = false, length = 120)
    @Builder.Default
    private String botName = "AI Concierge";

    @Column(name = "bot_instructions", columnDefinition = "TEXT")
    private String botInstructions;

    @Column(name = "llm_provider", nullable = false, length = 40)
    @Builder.Default
    private String llmProvider = "gemini";

    @Column(name = "llm_model", nullable = false, length = 100)
    @Builder.Default
    private String llmModel = "gemini-3.5-flash-lite";

    @Column(nullable = false, precision = 3, scale = 2)
    @Builder.Default
    private BigDecimal temperature = new BigDecimal("0.20");

    @Column(name = "escalation_email")
    private String escalationEmail;

    @Column(name = "require_booking_approval", nullable = false)
    @Builder.Default
    private boolean requireBookingApproval = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();
        if (this.publicId == null) {
            this.publicId = UUID.randomUUID();
        }
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = Instant.now();
    }
}
