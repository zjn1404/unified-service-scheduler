package com.servicescheduler.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.servicescheduler.common.exception.DomainValidationException;
import com.servicescheduler.common.exception.ResourceConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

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
    private static final Duration DEFAULT_TTL = Duration.ofHours(24);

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

        String cachedJson = redisTemplate.opsForValue().get(redisKey);
        if (cachedJson != null) {
            CachedIdempotencyRecord cached = deserialize(cachedJson, CachedIdempotencyRecord.class);
            if (!cached.requestHash().equals(requestHash)) {
                throw new ResourceConflictException(
                        "IDEMPOTENCY_KEY_MISMATCH",
                        "Idempotency-Key was already used with a different request payload.");
            }
            return deserialize(cached.responseJson(), responseType);
        }

        T response = action.get();
        String responseJson = serialize(response);
        String recordJson = serialize(new CachedIdempotencyRecord(requestHash, responseJson));
        redisTemplate.opsForValue().set(redisKey, recordJson, DEFAULT_TTL);
        return response;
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
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize idempotency payload", e);
        }
    }

    private <T> T deserialize(String json, Class<T> type) {
        try {
            return objectMapper.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to deserialize idempotency payload", e);
        }
    }

    private record CachedIdempotencyRecord(String requestHash, String responseJson) {}
}
