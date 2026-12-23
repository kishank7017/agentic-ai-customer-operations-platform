package com.kishan.backend.agent;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;

/**
 * HMAC-SHA256 service-to-service authentication between Spring Boot and FastAPI.
 * Signature payload format: "<timestamp>.<serviceName>.<method>.<path>.<bodySha256Hex>"
 */
@Service
public class InternalAuthService {

    public static final String HEADER_SERVICE_NAME = "X-Service-Name";
    public static final String HEADER_TIMESTAMP = "X-Service-Timestamp";
    public static final String HEADER_SIGNATURE = "X-Service-Signature";

    private static final String HMAC_ALGO = "HmacSHA256";

    @Value("${app.internal.service-secret}")
    private String sharedSecret;

    @Value("${app.internal.allowed-skew-seconds:300}")
    private long allowedSkewSeconds;

    public record SignatureHeaders(String serviceName, String timestamp, String signature) {}

    public SignatureHeaders sign(String serviceName, String method, String path, String body) {
        String ts = String.valueOf(Instant.now().getEpochSecond());
        String sig = computeSignature(ts, serviceName, method, path, body == null ? "" : body);
        return new SignatureHeaders(serviceName, ts, sig);
    }

    public boolean verify(String serviceName, String timestamp, String signature,
                          String method, String path, String body) {
        if (serviceName == null || serviceName.isBlank()
                || timestamp == null || timestamp.isBlank()
                || signature == null || signature.isBlank()) {
            return false;
        }
        long ts;
        try {
            ts = Long.parseLong(timestamp);
        } catch (NumberFormatException e) {
            return false;
        }
        long now = Instant.now().getEpochSecond();
        if (Math.abs(now - ts) > allowedSkewSeconds) {
            return false;
        }
        String expected = computeSignature(timestamp, serviceName, method, path, body == null ? "" : body);
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                signature.toLowerCase().getBytes(StandardCharsets.UTF_8)
        );
    }

    public String computeSignature(String timestamp, String serviceName, String method, String path, String body) {
        String bodyHash = sha256Hex(body);
        String canonical = timestamp + "." + serviceName + "." + method.toUpperCase() + "." + path + "." + bodyHash;
        try {
            Mac mac = Mac.getInstance(HMAC_ALGO);
            mac.init(new SecretKeySpec(sharedSecret.getBytes(StandardCharsets.UTF_8), HMAC_ALGO));
            return HexFormat.of().formatHex(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to compute HMAC signature", e);
        }
    }

    private String sha256Hex(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
