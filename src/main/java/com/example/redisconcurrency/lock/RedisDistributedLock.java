package com.example.redisconcurrency.lock;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import com.example.redisconcurrency.config.AppProperties;
import com.example.redisconcurrency.exception.LockAcquisitionException;

/**
 * Distributed lock built on Redis SET NX PX.
 *
 * <p>Each lock holds a random token so only the owner can release it: the
 * unlock step is a Lua script that compares the stored token before deleting,
 * which prevents a slow client from releasing a lock that has already expired
 * and been re-acquired by someone else.
 */
@Component
public class RedisDistributedLock {

    private static final Logger log = LoggerFactory.getLogger(RedisDistributedLock.class);

    private static final String LOCK_PREFIX = "lock:";

    private static final DefaultRedisScript<Long> UNLOCK_SCRIPT = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[1]) == ARGV[1] then
                return redis.call('DEL', KEYS[1])
            end
            return 0
            """, Long.class);

    private final StringRedisTemplate redisTemplate;
    private final Duration lockTtl;
    private final Duration waitTimeout;
    private final Duration retryInterval;

    public RedisDistributedLock(StringRedisTemplate redisTemplate, AppProperties properties) {
        this.redisTemplate = redisTemplate;
        this.lockTtl = properties.lock().ttl();
        this.waitTimeout = properties.lock().waitTimeout();
        this.retryInterval = properties.lock().retryInterval();
    }

    /**
     * Runs {@code action} while holding the lock for {@code resource}.
     * Waits up to the configured timeout to acquire the lock, then fails with
     * {@link LockAcquisitionException}.
     */
    public <T> T executeWithLock(String resource, Supplier<T> action) {
        String key = LOCK_PREFIX + resource;
        String token = UUID.randomUUID().toString();
        long deadline = System.nanoTime() + waitTimeout.toNanos();

        while (!tryAcquire(key, token)) {
            if (System.nanoTime() >= deadline) {
                throw new LockAcquisitionException(
                        "Could not acquire lock for '%s' within %s".formatted(resource, waitTimeout));
            }
            sleep(retryInterval);
        }
        log.debug("Lock acquired: {} (token={})", key, token);
        try {
            return action.get();
        } finally {
            release(key, token);
        }
    }

    private boolean tryAcquire(String key, String token) {
        return Boolean.TRUE.equals(redisTemplate.opsForValue().setIfAbsent(key, token, lockTtl));
    }

    private void release(String key, String token) {
        Long deleted = redisTemplate.execute(UNLOCK_SCRIPT, List.of(key), token);
        if (deleted == null || deleted == 0) {
            log.warn("Lock {} was not released by owner (expired or stolen)", key);
        } else {
            log.debug("Lock released: {}", key);
        }
    }

    private void sleep(Duration duration) {
        try {
            Thread.sleep(duration.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LockAcquisitionException("Interrupted while waiting for lock");
        }
    }
}
