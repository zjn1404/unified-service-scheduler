package com.servicescheduler.service;

import com.servicescheduler.common.exception.DomainValidationException;
import com.servicescheduler.common.exception.ResourceConflictException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class IdempotencyServiceTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOps;

    private ObjectMapper objectMapper;
    private IdempotencyService idempotencyService;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        idempotencyService = new IdempotencyService(redisTemplate, objectMapper);
    }

    @Test
    void rejectsMissingOrBlankKey() {
        assertThatThrownBy(() -> idempotencyService.executeIdempotent("op", null, "p", String.class, () -> "ok"))
                .isInstanceOf(DomainValidationException.class)
                .hasMessageContaining("required");
        assertThatThrownBy(() -> idempotencyService.executeIdempotent("op", "  ", "p", String.class, () -> "ok"))
                .isInstanceOf(DomainValidationException.class);
    }

    @Test
    void sameKeyAndSamePayload_returnsCachedResultWithoutReExecuting() {
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        String key = "idempotency:op:k1";
        String requestHash = hash("payload-1");
        String completedRecord = objectMapper.writeValueAsString(
                new IdempotencyService.CachedIdempotencyRecord(
                        IdempotencyService.State.COMPLETED, requestHash, objectMapper.writeValueAsString("cached-ok")));

        when(valueOps.setIfAbsent(eq(key), any(), any(Duration.class))).thenReturn(false);
        when(valueOps.get(key)).thenReturn(completedRecord);

        AtomicInteger calls = new AtomicInteger(0);
        String result = idempotencyService.executeIdempotent("op", "k1", "payload-1", String.class, () -> {
            calls.incrementAndGet();
            return "fresh";
        });

        assertThat(result).isEqualTo("cached-ok");
        assertThat(calls.get()).isZero();
    }

    @Test
    void sameKeyAndDifferentPayload_throwsMismatchConflict() {
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        String key = "idempotency:op:k2";
        String originalHash = hash("payload-1");
        String completedRecord = objectMapper.writeValueAsString(
                new IdempotencyService.CachedIdempotencyRecord(
                        IdempotencyService.State.COMPLETED, originalHash, objectMapper.writeValueAsString("ok")));

        when(valueOps.setIfAbsent(eq(key), any(), any(Duration.class))).thenReturn(false);
        when(valueOps.get(key)).thenReturn(completedRecord);

        assertThatThrownBy(() -> idempotencyService.executeIdempotent(
                "op", "k2", "payload-2", String.class, () -> "should-not-run"))
                .isInstanceOf(ResourceConflictException.class)
                .hasMessageContaining("different request payload");
    }

    @Test
    void retryWhileInProgress_waitsForCompletedResultWithoutReExecuting() {
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        String key = "idempotency:op:k3";
        String requestHash = hash("payload-1");
        String inProgressRecord = objectMapper.writeValueAsString(
                new IdempotencyService.CachedIdempotencyRecord(
                        IdempotencyService.State.IN_PROGRESS, requestHash, null));
        String completedRecord = objectMapper.writeValueAsString(
                new IdempotencyService.CachedIdempotencyRecord(
                        IdempotencyService.State.COMPLETED, requestHash, objectMapper.writeValueAsString("winner-result")));

        when(valueOps.setIfAbsent(eq(key), any(), any(Duration.class))).thenReturn(false);
        when(valueOps.get(key)).thenReturn(inProgressRecord, inProgressRecord, completedRecord);

        AtomicInteger calls = new AtomicInteger(0);
        String result = idempotencyService.executeIdempotent("op", "k3", "payload-1", String.class, () -> {
            calls.incrementAndGet();
            return "duplicate";
        });

        assertThat(result).isEqualTo("winner-result");
        assertThat(calls.get()).isZero();
    }

    private String hash(Object payload) {
        try {
            String json = objectMapper.writeValueAsString(payload);
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
