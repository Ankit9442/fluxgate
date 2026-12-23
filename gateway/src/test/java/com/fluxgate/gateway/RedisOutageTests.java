package com.fluxgate.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpRequest;

import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

class RedisOutageTests extends AbstractGatewayTest {

    @DynamicPropertySource
    static void infrastructure(DynamicPropertyRegistry registry) {
        int nothingListens = closedPort();
        registry.add("spring.data.redis.host", () -> "localhost");
        registry.add("spring.data.redis.port", () -> nothingListens);
        registry.add("spring.kafka.bootstrap-servers", kafka::getBootstrapServers);
    }

    @Autowired
    MeterRegistry metrics;

    @Test
    void requestsAreCheckedDirectlyAndNotRateLimited() throws Exception {
        var org = newOrg(route("/orders", targetUrl(), 1));

        assertThat(status(request(org, "/orders"))).isEqualTo(200);
        assertThat(status(request(org, "/orders"))).isEqualTo(200);
        assertThat(status(request("/orders").header("X-API-Key", newKey()))).isEqualTo(401);
        assertThat(metrics.counter("fluxgate.ratelimit.skipped").count()).isGreaterThanOrEqualTo(2);
        assertThat(status(request("/actuator/health"))).isEqualTo(200);
    }

    @Test
    void idempotentRequestsAreRefused() throws Exception {
        var org = newOrg();

        assertThat(status(post(org, "/orders", "key-1", "{}"))).isEqualTo(503);
        assertThat(Stubs.received).isEmpty();
    }
}
