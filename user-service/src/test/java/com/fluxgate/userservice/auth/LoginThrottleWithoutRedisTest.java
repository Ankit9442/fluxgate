package com.fluxgate.userservice.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.net.ServerSocket;
import java.time.Duration;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

class LoginThrottleWithoutRedisTest {

    @Test
    void loginsAreAllowedAndCountedInAMetric() throws Exception {
        int closedPort;
        try (var socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }
        var connections = new LettuceConnectionFactory(new RedisStandaloneConfiguration("localhost", closedPort),
                LettuceClientConfiguration.builder().commandTimeout(Duration.ofMillis(500)).build());
        connections.afterPropertiesSet();
        var metrics = new SimpleMeterRegistry();
        var throttle = new LoginThrottle(new StringRedisTemplate(connections),
                new LoginThrottleProperties(5, 20, Duration.ofMinutes(15)), metrics);

        try {
            assertThatCode(() -> {
                throttle.reserve("user@example.com", "10.0.0.1");
                throttle.succeeded("user@example.com", "10.0.0.1");
            }).doesNotThrowAnyException();
            assertThat(metrics.counter("fluxgate.login.throttle.unavailable").count()).isEqualTo(2);
        }
        finally {
            connections.destroy();
        }
    }
}
