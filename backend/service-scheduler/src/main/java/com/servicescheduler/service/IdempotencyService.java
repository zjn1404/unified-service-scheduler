package com.servicescheduler.service;

import com.servicescheduler.common.exception.DomainValidationException;
import com.servicescheduler.common.exception.ResourceConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.function.Supplier;

@Service
@RequiredArgsConstructor
public class IdempotencyService {

    private static final String KEY_PREFIX = "idempotency:";
    private static final Duration IN_PROGRESS_TTL = Duration.ofSeconds(30);
    private static final Duration COMPLETED_TTL = Duration.ofHours(24);
    private static final int MAX_POLL_ATTEMPTS = 20;
    private static final long POLL_INTERVAL_MS = 50L;

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public <T> T executeIdempotent(
            String operation,
            String idempotencyKey,
            Object requestPayload,
            Class<T> responseType,
            Supplier<T> action) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new DomainValidationException(
                    "MISSING_IDEMPOTENCY_KEY",
                    "Idempotency-Key header is required.");
        }

        String redisKey = KEY_PREFIX + operation + ":" + idempotencyKey.trim();
        String requestHash = hashPayload(requestPayload);
        String inProgressJson = serialize(new CachedIdempotencyRecord(State.IN_PROGRESS, requestHash, null));

        for (int attempt = 0; attempt < 2; attempt++) {
            Boolean claimed = redisTemplate.opsForValue().setIfAbsent(redisKey, inProgressJson, IN_PROGRESS_TTL);
            if (Boolean.TRUE.equals(claimed)) {
                return executeAndStore(redisKey, requestHash, action);
            }

            String existingJson = redisTemplate.opsForValue().get(redisKey);
            if (existingJson == null) {
                continue;
            }

            CachedIdempotencyRecord existing = deserialize(existingJson, CachedIdempotencyRecord.class);
            if (!existing.requestHash().equals(requestHash)) {
                throw new ResourceConflictException(
                        "IDEMPOTENCY_KEY_MISMATCH",
                        "Idempotency-Key was already used with a different request payload.");
            }

            if (existing.state() == State.COMPLETED) {
                return deserialize(existing.responseJson(), responseType);
            }

            // Key is IN_PROGRESS by a concurrent request; poll briefly for completion
            T polled = pollForCompletion(redisKey, requestHash, responseType);
            if (polled != null) {
                return polled;
            }
        }

        throw new ResourceConflictException(
                "IDEMPOTENCY_IN_PROGRESS",
                "A request with this Idempotency-Key is currently in progress. Please retry shortly.");
    }

    private <T> T executeAndStore(String redisKey, String requestHash, Supplier<T> action) {
        T response;
        try {
            response = action.get();
        } catch (RuntimeException ex) {
            redisTemplate.delete(redisKey);
            throw ex;
        }

        String responseJson = serialize(response);
        String completedJson = serialize(new CachedIdempotencyRecord(State.COMPLETED, requestHash, responseJson));
        redisTemplate.opsForValue().set(redisKey, completedJson, COMPLETED_TTL);
        return response;
    }

    private <T> T pollForCompletion(String redisKey, String requestHash, Class<T> responseType) {
        for (int i = 0; i < MAX_POLL_ATTEMPTS; i++) {
            try {
                Thread.sleep(POLL_INTERVAL_MS);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                throw new ResourceConflictException(
                        "IDEMPOTENCY_IN_PROGRESS",
                        "Interrupted while waiting for in-progress idempotent request.");
            }

            String json = redisTemplate.opsForValue().get(redisKey);
            if (json == null) {
                return null;
            }
            CachedIdempotencyRecord record = deserialize(json, CachedIdempotencyRecord.class);
            if (!record.requestHash().equals(requestHash)) {
                throw new ResourceConflictException(
                        "IDEMPOTENCY_KEY_MISMATCH",
                        "Idempotency-Key was already used with a different request payload.");
            }
            if (record.state() == State.COMPLETED) {
                return deserialize(record.responseJson(), responseType);
            }
        }
        return null;
    }

    private String hashPayload(Object payload) {
        String json = payload != null ? serialize(payload) : "";
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(json.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    private String serialize(Object value) {
        return objectMapper.writeValueAsString(value);
    }

    private <T> T deserialize(String json, Class<T> type) {
        return objectMapper.readValue(json, type);
    }

    public enum State {
        IN_PROGRESS,
        COMPLETED
    }

    public record CachedIdempotencyRecord(State state, String requestHash, String responseJson) {}
}
