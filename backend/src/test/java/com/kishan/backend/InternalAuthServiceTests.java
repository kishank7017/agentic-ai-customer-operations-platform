package com.kishan.backend;

import com.kishan.backend.agent.InternalAuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class InternalAuthServiceTests {

    private InternalAuthService authService;

    @BeforeEach
    void setUp() {
        authService = new InternalAuthService();
        ReflectionTestUtils.setField(authService, "sharedSecret", "unit-test-shared-secret-32-chars-minimum");
        ReflectionTestUtils.setField(authService, "allowedSkewSeconds", 300L);
    }

    @Test
    void validSignaturePassesVerification() {
        String body = "{\"business_id\":\"123\",\"query\":\"check-in\"}";
        var headers = authService.sign("fastapi-agent", "POST", "/api/internal/v1/bookings", body);
        assertTrue(authService.verify(
                headers.serviceName(), headers.timestamp(), headers.signature(),
                "POST", "/api/internal/v1/bookings", body));
    }

    @Test
    void tamperedBodyFailsVerification() {
        String body = "{\"roomsBooked\":1}";
        var headers = authService.sign("fastapi-agent", "POST", "/api/internal/v1/bookings", body);
        assertFalse(authService.verify(
                headers.serviceName(), headers.timestamp(), headers.signature(),
                "POST", "/api/internal/v1/bookings", "{\"roomsBooked\":10}"));
    }

    @Test
    void tamperedPathFailsVerification() {
        var headers = authService.sign("fastapi-agent", "POST", "/api/internal/v1/bookings", "{}");
        assertFalse(authService.verify(
                headers.serviceName(), headers.timestamp(), headers.signature(),
                "POST", "/api/internal/v1/tickets", "{}"));
    }

    @Test
    void expiredTimestampFailsReplayCheck() {
        String oldTs = String.valueOf(Instant.now().getEpochSecond() - 600);
        String sig = authService.computeSignature(oldTs, "fastapi-agent", "POST", "/api/internal/v1/bookings", "{}");
        assertFalse(authService.verify(
                "fastapi-agent", oldTs, sig, "POST", "/api/internal/v1/bookings", "{}"));
    }

    @Test
    void missingHeadersFailVerification() {
        assertFalse(authService.verify(null, "123", "abc", "POST", "/path", "{}"));
        assertFalse(authService.verify("svc", "", "abc", "POST", "/path", "{}"));
    }
}
