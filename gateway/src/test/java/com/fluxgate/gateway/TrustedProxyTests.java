package com.fluxgate.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

/** The test client plays the proxy. */
@TestPropertySource(properties = "fluxgate.trusted-proxy=127.0.0.1,::1")
class TrustedProxyTests extends AbstractGatewayTest {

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
    void clientsBehindTheProxyAreLimitedSeparately() throws Exception {
        for (int i = 0; i < 20; i++) {
            assertThat(guess("203.0.113.1")).isEqualTo(401);
        }

        assertThat(guess("203.0.113.1")).isEqualTo(429);
        assertThat(guess("203.0.113.2")).isEqualTo(401);
    }

    @Test
    void theRateLimitStaysPerKeyWhateverTheAddress() {
        var org = newOrg(route("/orders", targetUrl(), 5));

        var responses = concurrently(15, i -> request(org, "/orders").header("X-Forwarded-For", "203.0.113." + i));

        assertThat(responses).filteredOn(r -> r.statusCode() == 200).hasSize(5);
    }

    private int guess(String forwardedFor) throws Exception {
        return status(request("/orders").header("X-API-Key", newKey()).header("X-Forwarded-For", forwardedFor));
    }
}
