package com.fluxgate.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpRequest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fluxgate.common.events.Topics;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

class UsageEventTests extends AbstractGatewayTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @DynamicPropertySource
    static void infrastructure(DynamicPropertyRegistry registry) {
        redisAndKafka(registry);
    }

    @Test
    void anEventCarriesIdsAndNumbersAndNothingFromTheRequest() throws Exception {
        var org = newOrg();
        status(request(org, "/orders/secret-path?token=secret-query")
                .header("Authorization", "Bearer secret-header")
                .POST(HttpRequest.BodyPublishers.ofString("secret-body")));

        var event = events(org, 1).getFirst();

        assertThat(event.keySet()).containsExactlyInAnyOrder("eventId", "orgId", "keyId", "routeId", "method",
                "status", "latencyMs", "occurredAt");
        assertThat(event.toString()).doesNotContain("secret", org.key(), "/orders");
        assertThat(event).containsEntry("orgId", org.id().toString())
                .containsEntry("keyId", org.keyId().toString())
                .containsEntry("routeId", Stubs.routes.get(org.id().toString()).getFirst().id().toString())
                .containsEntry("method", "POST")
                .containsEntry("status", 200);
        assertThat(Instant.parse((String) event.get("occurredAt")))
                .isBetween(Instant.now().minusSeconds(60), Instant.now());
    }

    @Test
    void countsRejectionsReplaysAndGatewayErrorsOncePerRequest() throws Exception {
        var limited = route("/limited", targetUrl(), 1);
        var open = route("/orders", targetUrl(), 1000);
        var dead = route("/dead", "http://localhost:" + closedPort(), 1000);
        var org = newOrg(limited, open, dead);

        status(request(org, "/limited"));
        status(request(org, "/limited"));
        status(post(org, "/orders", "one", "{}"));
        status(post(org, "/orders", "one", "{}"));
        status(post(org, "/orders", "one", "{\"other\":1}"));
        status(request(org, "/orders").DELETE());
        status(request(org, "/dead"));
        status(request(org, "/orders/slow/4000"));
        status(request(org, "/orders/status/503"));

        assertThat(events(org, 9)).extracting(event -> event.get("status"))
                .containsExactlyInAnyOrder(200, 429, 200, 200, 422, 405, 502, 504, 503);
    }

    @Test
    void aClientThatGivesUpIsRecordedAs499() throws Exception {
        var org = newOrg();
        try {
            send(request(org, "/orders/slow/2000").timeout(Duration.ofMillis(500)));
        }
        catch (java.net.http.HttpTimeoutException expected) {
            // the client has closed the connection
        }

        assertThat(events(org, 1).getFirst()).containsEntry("status", 499);
    }

    @Test
    void doesNotCountRequestsThatNeverReachARoute() throws Exception {
        var org = newOrg();
        assertThat(status(request("/orders"))).isEqualTo(401);
        assertThat(status(request(org, "/nowhere"))).isEqualTo(404);
        assertThat(status(request(org, "/orders//x"))).isEqualTo(400);
        assertThat(status(request(org, "/orders"))).isEqualTo(200);

        assertThat(events(org, 1)).extracting(event -> event.get("status")).containsExactly(200);
    }

    /** Waits for the organization's events, then a little longer for any that should not be there. */
    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> events(Org org, int expected) {
        var found = new ArrayList<Map<String, Object>>();
        Map<String, Object> config = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        try (var consumer = new KafkaConsumer<>(config, new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of(Topics.USAGE));
            long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
            long settled = 0;
            while (System.nanoTime() < deadline && (settled == 0 || System.nanoTime() < settled)) {
                for (var record : consumer.poll(Duration.ofMillis(200))) {
                    if (org.id().toString().equals(record.key())) {
                        found.add(JSON.readValue(record.value(), Map.class));
                    }
                }
                if (settled == 0 && found.size() >= expected) {
                    settled = System.nanoTime() + Duration.ofSeconds(2).toNanos();
                }
            }
        }
        assertThat(found).hasSize(expected);
        return found;
    }
}
