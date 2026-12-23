package com.fluxgate.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpRequest;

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
}
