package com.kishan.backend.knowledge;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * Lightweight zero-dependency Redis RESP publisher for enqueueing background jobs
 * (e.g., document ingestion) onto a Redis list consumed by the Python worker.
 */
@Service
public class RedisJobPublisher {

    private static final Logger log = LoggerFactory.getLogger(RedisJobPublisher.class);

    @Value("${app.redis.host:localhost}")
    private String host;

    @Value("${app.redis.port:6379}")
    private int port;

    @Value("${app.redis.password:}")
    private String password;

    @Value("${app.redis.ingestion-queue:knowledge:ingestion:jobs}")
    private String queueName;

    @Value("${app.redis.enabled:true}")
    private boolean enabled;

    public boolean enqueueIngestionJob(String payloadJson) {
        if (!enabled) {
            return false;
        }
        return lpush(queueName, payloadJson);
    }

    public boolean lpush(String key, String value) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 1500);
            socket.setSoTimeout(2000);
            OutputStream out = socket.getOutputStream();
            BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));

            if (password != null && !password.isBlank()) {
                out.write(encodeCommand("AUTH", password));
                out.flush();
                String authResp = in.readLine();
                if (authResp == null || authResp.startsWith("-")) {
                    log.warn("Redis AUTH failed: {}", authResp);
                    return false;
                }
            }

            out.write(encodeCommand("LPUSH", key, value));
            out.flush();
            String resp = in.readLine();
            if (resp != null && resp.startsWith(":")) {
                return true;
            }
            log.warn("Unexpected Redis LPUSH response: {}", resp);
            return false;
        } catch (IOException e) {
            log.warn("Redis unavailable at {}:{} - job kept in PENDING state ({})", host, port, e.getMessage());
            return false;
        }
    }

    public boolean ping() {
        if (!enabled) return false;
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 1000);
            socket.setSoTimeout(1000);
            OutputStream out = socket.getOutputStream();
            BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            if (password != null && !password.isBlank()) {
                out.write(encodeCommand("AUTH", password));
                out.flush();
                in.readLine();
            }
            out.write(encodeCommand("PING"));
            out.flush();
            String resp = in.readLine();
            return resp != null && resp.contains("PONG");
        } catch (IOException e) {
            return false;
        }
    }

    private byte[] encodeCommand(String... args) {
        StringBuilder sb = new StringBuilder();
        sb.append("*").append(args.length).append("\r\n");
        for (String arg : args) {
            byte[] bytes = arg.getBytes(StandardCharsets.UTF_8);
            sb.append("$").append(bytes.length).append("\r\n");
            sb.append(arg).append("\r\n");
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }
}
