package com.fluxgate.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

class KafkaOutageTests extends AbstractGatewayTest {

    @DynamicPropertySource
    static void infrastructure(DynamicPropertyRegistry registry) {
        int nothingListens = closedPort();
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
        registry.add("spring.kafka.bootstrap-servers", () -> "localhost:" + nothingListens);
        registry.add("spring.kafka.admin.properties.default.api.timeout.ms", () -> "2000");
    }

    @Test
    void theGatewayStartsAndServes() throws Exception {
        assertThat(status(request(newOrg(), "/orders"))).isEqualTo(200);
        assertThat(status(request("/actuator/health"))).isEqualTo(200);
    }

    @Test
    void publishingUsageNeverSlowsRequestsDown() throws Exception {
        var org = newOrg();
        status(request(org, "/orders"));

        long start = System.nanoTime();
        for (int i = 0; i < 20; i++) {
            assertThat(status(request(org, "/orders"))).isEqualTo(200);
        }

        // One blocked send takes 2 seconds, so waiting for Kafka even once would show
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(2));
    }
}
