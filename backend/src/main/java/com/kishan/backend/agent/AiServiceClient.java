package com.kishan.backend.agent;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import com.kishan.backend.common.RequestIdFilter;
import com.kishan.backend.common.ServiceUnavailableException;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Resilient HTTP client for Spring Boot -> FastAPI AI service calls.
 * Features:
 * - HMAC-SHA256 service-to-service signing
 * - Correlation X-Request-Id propagation
 * - Strict timeouts
 * - Bounded retry with exponential backoff (only on safe/idempotent failures)
 * - Lightweight circuit breaker to prevent cascading failures when AI service is down
 */
@Service
@RequiredArgsConstructor
public class AiServiceClient {

    private static final Logger log = LoggerFactory.getLogger(AiServiceClient.class);
    private static final int CIRCUIT_FAILURE_THRESHOLD = 5;
    private static final long CIRCUIT_OPEN_MS = 20_000L;

    private final InternalAuthService internalAuthService;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private final AtomicInteger consecutiveFailures = new AtomicInteger(0);
    private final AtomicLong circuitOpenUntil = new AtomicLong(0);

    @Value("${app.ai-service.base-url:http://localhost:8000}")
    private String baseUrl;

    @Value("${app.ai-service.timeout-seconds:30}")
    private int timeoutSeconds;

    @Value("${app.ai-service.max-retries:2}")
    private int maxRetries;

    public Map<String, Object> runChatTurn(Map<String, Object> payload) {
        return postJson("/internal/v1/agent/chat", payload, false);
    }

    public Map<String, Object> resumeApproval(Map<String, Object> payload) {
        return postJson("/internal/v1/agent/resume", payload, false);
    }

    public Map<String, Object> searchKnowledge(UUID businessId, String query, int topK) {
        return postJson("/internal/v1/rag/search", Map.of(
                "business_id", businessId.toString(),
                "query", query,
                "top_k", topK
        ), true);
    }

    public Map<String, Object> ingestDocumentBase64(
            UUID documentId,
            UUID businessId,
            String fileName,
            String contentType,
            String chunkingStrategy,
            byte[] content) {
        String b64 = java.util.Base64.getEncoder().encodeToString(content);
        return postJson("/internal/v1/rag/ingest", Map.of(
                "document_id", documentId.toString(),
                "business_id", businessId.toString(),
                "file_name", fileName,
                "content_type", contentType,
                "chunking_strategy", chunkingStrategy,
                "content_base64", b64
        ), false);
    }

    private Map<String, Object> postJson(String path, Map<String, Object> payload, boolean retryOnTimeout) {
        long now = System.currentTimeMillis();
        if (now < circuitOpenUntil.get()) {
            throw new ServiceUnavailableException("AI service circuit breaker is open; please retry shortly.");
        }

        String jsonBody;
        try {
            jsonBody = objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize AI service payload", e);
        }

        int attempts = retryOnTimeout ? (maxRetries + 1) : 1;
        Exception lastErr = null;

        for (int attempt = 1; attempt <= attempts; attempt++) {
            try {
                InternalAuthService.SignatureHeaders sig =
                        internalAuthService.sign("spring-backend", "POST", path, jsonBody);

                String reqId = MDC.get(RequestIdFilter.MDC_KEY);
                if (reqId == null) reqId = UUID.randomUUID().toString();

                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl + path))
                        .timeout(Duration.ofSeconds(timeoutSeconds))
                        .header("Content-Type", "application/json")
                        .header(RequestIdFilter.REQUEST_ID_HEADER, reqId)
                        .header(InternalAuthService.HEADER_SERVICE_NAME, sig.serviceName())
                        .header(InternalAuthService.HEADER_TIMESTAMP, sig.timestamp())
                        .header(InternalAuthService.HEADER_SIGNATURE, sig.signature())
                        .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                        .build();

                HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

                if (response.statusCode() >= 200 && response.statusCode() < 300) {
                    consecutiveFailures.set(0);
                    circuitOpenUntil.set(0);
                    return objectMapper.readValue(response.body(), new TypeReference<>() {});
                }

                if (response.statusCode() >= 500 || response.statusCode() == 429) {
                    recordFailure();
                    lastErr = new ServiceUnavailableException("AI service returned HTTP " + response.statusCode());
                    if (attempt < attempts) {
                        sleepBackoff(attempt);
                        continue;
                    }
                    throw (ServiceUnavailableException) lastErr;
                }

                throw new IllegalArgumentException("AI service rejected request: HTTP " + response.statusCode());
            } catch (ServiceUnavailableException e) {
                lastErr = e;
            } catch (IllegalArgumentException e) {
                throw e;
            } catch (Exception e) {
                recordFailure();
                lastErr = e;
                log.warn("AI service call failed (attempt {}/{}): {}", attempt, attempts, e.getMessage());
                if (attempt < attempts) {
                    sleepBackoff(attempt);
                }
            }
        }

        throw new ServiceUnavailableException("AI service is currently unavailable", lastErr);
    }

    private void recordFailure() {
        if (consecutiveFailures.incrementAndGet() >= CIRCUIT_FAILURE_THRESHOLD) {
            circuitOpenUntil.set(System.currentTimeMillis() + CIRCUIT_OPEN_MS);
            log.warn("Opened AI service circuit breaker for {} ms", CIRCUIT_OPEN_MS);
        }
    }

    private void sleepBackoff(int attempt) {
        try {
            Thread.sleep(250L * (1L << (attempt - 1)));
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }
}
