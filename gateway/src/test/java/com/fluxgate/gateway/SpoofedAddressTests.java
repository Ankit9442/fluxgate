package com.fluxgate.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** No trusted proxy, which is the default. */
class SpoofedAddressTests extends AbstractGatewayTest {

    @DynamicPropertySource
    static void infrastructure(DynamicPropertyRegistry registry) {
        redisAndKafka(registry);
    }

    @Autowired
    StringRedisTemplate redisTemplate;

    @BeforeEach
    void emptyRedis() {
        redisTemplate.execute((RedisCallback<Object>) connection -> {
            connection.serverCommands().flushAll();
            return null;
        });
    }

    @Test
    void rotatingTheHeaderDoesNotEscapeTheKeyFailureLimit() {
        var guesses = concurrently(30, i -> request("/orders")
                .header("X-API-Key", newKey())
                .header("X-Forwarded-For", "203.0.113." + i));

        assertThat(guesses).filteredOn(r -> r.statusCode() == 401).hasSize(20);
        assertThat(guesses).filteredOn(r -> r.statusCode() == 429).hasSize(10);
    }

    @Test
    void rotatingTheHeaderDoesNotEscapeTheRateLimit() {
        var org = newOrg(route("/orders", targetUrl(), 5));

        var responses = concurrently(15, i -> request(org, "/orders").header("X-Forwarded-For", "203.0.113." + i));

        assertThat(responses).filteredOn(r -> r.statusCode() == 200).hasSize(5);
        assertThat(responses).filteredOn(r -> r.statusCode() == 429).hasSize(10);
    }
}
