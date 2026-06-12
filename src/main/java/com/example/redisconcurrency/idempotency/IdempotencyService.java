package com.example.redisconcurrency.idempotency;

import java.time.Duration;
import java.util.Optional;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import com.example.redisconcurrency.config.AppProperties;
import com.example.redisconcurrency.exception.RequestInProgressException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Idempotency guard backed by Redis.
 *
 * <p>Flow for a given (user, idempotency-key) pair:
 * <ol>
 *   <li>If a cached response exists, return it without re-executing.</li>
 *   <li>Atomically claim an in-flight marker (SET NX). If another request is
 *       already processing the same key, fail with 409.</li>
 *   <li>Execute the business action, cache the response with a TTL, release
 *       the marker.</li>
 * </ol>
 * The in-flight marker has its own short TTL so a crashed worker cannot block
 * the key forever.
 */
@Service
public class IdempotencyService {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyService.class);

    private static final String RESPONSE_KEY = "idempotency:%s:%s:response";
    private static final String IN_FLIGHT_KEY = "idempotency:%s:%s:in-flight";

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final Duration responseTtl;
    private final Duration inFlightTtl;

    public IdempotencyService(StringRedisTemplate redisTemplate,
                              ObjectMapper objectMapper,
                              AppProperties properties) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.responseTtl = properties.idempotency().responseTtl();
        this.inFlightTtl = properties.idempotency().inFlightTtl();
    }

    public <T> IdempotentResult<T> execute(String userId, String idempotencyKey,
                                           Class<T> responseType, Supplier<T> action) {
        String responseKey = RESPONSE_KEY.formatted(userId, idempotencyKey);
        String inFlightKey = IN_FLIGHT_KEY.formatted(userId, idempotencyKey);

        Optional<T> cached = readCached(responseKey, responseType);
        if (cached.isPresent()) {
            log.debug("Idempotency replay for key={} user={}", idempotencyKey, userId);
            return new IdempotentResult<>(cached.get(), true);
        }

        boolean claimed = Boolean.TRUE.equals(
                redisTemplate.opsForValue().setIfAbsent(inFlightKey, "1", inFlightTtl));
        if (!claimed) {
            throw new RequestInProgressException(
                    "A request with idempotency key '%s' is already being processed".formatted(idempotencyKey));
        }

        try {
            // Double-check: another request may have completed between the
            // cache read and the claim.
            Optional<T> raced = readCached(responseKey, responseType);
            if (raced.isPresent()) {
                return new IdempotentResult<>(raced.get(), true);
            }

            T result = action.get();
            redisTemplate.opsForValue().set(responseKey, serialize(result), responseTtl);
            return new IdempotentResult<>(result, false);
        } finally {
            redisTemplate.delete(inFlightKey);
        }
    }

    private <T> Optional<T> readCached(String responseKey, Class<T> responseType) {
        String json = redisTemplate.opsForValue().get(responseKey);
        if (json == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(objectMapper.readValue(json, responseType));
        } catch (JsonProcessingException e) {
            log.warn("Corrupt cached idempotent response at {}, evicting", responseKey, e);
            redisTemplate.delete(responseKey);
            return Optional.empty();
        }
    }

    private String serialize(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize idempotent response", e);
        }
    }

    /**
     * @param replayed true when the response was served from the idempotency
     *                 cache instead of executing the action again
     */
    public record IdempotentResult<T>(T response, boolean replayed) {
    }
}
