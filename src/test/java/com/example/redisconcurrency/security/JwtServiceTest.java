package com.example.redisconcurrency.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;

import com.example.redisconcurrency.config.AppProperties;

class JwtServiceTest {

    private static final String SECRET = "test-secret-key-that-is-long-enough-for-hs256!";

    private JwtService jwtService;

    @BeforeEach
    void setUp() {
        jwtService = new JwtService(new AppProperties(
                new AppProperties.Jwt(SECRET, 3_600_000L, "test-issuer"),
                new AppProperties.Idempotency(Duration.ofHours(24), Duration.ofSeconds(30)),
                new AppProperties.Lock(Duration.ofSeconds(10), Duration.ofSeconds(5), Duration.ofMillis(50))));
    }

    private UserDetails demoUser() {
        return User.builder()
                .username("alice")
                .password("irrelevant")
                .roles("USER", "ADMIN")
                .build();
    }

    @Test
    void generatedTokenIsValidAndCarriesSubjectAndRoles() {
        String token = jwtService.generateToken(demoUser());

        assertThat(jwtService.isValid(token)).isTrue();
        assertThat(jwtService.extractUsername(token)).isEqualTo("alice");
        assertThat(jwtService.extractRoles(token))
                .containsExactlyInAnyOrder("ROLE_USER", "ROLE_ADMIN");
    }

    @Test
    void tamperedTokenIsRejected() {
        String token = jwtService.generateToken(demoUser());
        String tampered = token.substring(0, token.length() - 4) + "xxxx";

        assertThat(jwtService.isValid(tampered)).isFalse();
    }

    @Test
    void tokenSignedWithDifferentKeyIsRejected() {
        JwtService other = new JwtService(new AppProperties(
                new AppProperties.Jwt("another-secret-key-that-is-long-enough-0123456789",
                        3_600_000L, "test-issuer"),
                new AppProperties.Idempotency(Duration.ofHours(24), Duration.ofSeconds(30)),
                new AppProperties.Lock(Duration.ofSeconds(10), Duration.ofSeconds(5), Duration.ofMillis(50))));

        String token = other.generateToken(demoUser());

        assertThat(jwtService.isValid(token)).isFalse();
    }

    @Test
    void expiredTokenIsRejected() {
        JwtService shortLived = new JwtService(new AppProperties(
                new AppProperties.Jwt(SECRET, -1_000L, "test-issuer"),
                new AppProperties.Idempotency(Duration.ofHours(24), Duration.ofSeconds(30)),
                new AppProperties.Lock(Duration.ofSeconds(10), Duration.ofSeconds(5), Duration.ofMillis(50))));

        String token = shortLived.generateToken(demoUser());

        assertThat(jwtService.isValid(token)).isFalse();
    }

    @Test
    void garbageTokenIsRejected() {
        assertThat(jwtService.isValid("not-a-jwt")).isFalse();
    }
}
