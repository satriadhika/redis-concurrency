package com.example.redisconcurrency.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public record AppProperties(Jwt jwt, Idempotency idempotency, Lock lock) {

    public record Jwt(String secret, long expirationMs, String issuer) {
    }

    public record Idempotency(Duration responseTtl, Duration inFlightTtl) {
    }

    public record Lock(Duration ttl, Duration waitTimeout, Duration retryInterval) {
    }
}
