package com.fluxgate.userservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fluxgate.common.events.Topics;
import com.fluxgate.userservice.security.Secrets;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;

class ConfigEventTests extends AbstractIntegrationTest {

    @Test
    void committedRouteChangesAndRevocationsArePublished() throws Exception {
        var owner = signup();
        String orgId = read(send(as(owner, get("/api/me"))), "$.organizationId");

        String url = "/api/routes/" + ConfigEventTests.<String>read(
                send(as(owner, json(post("/api/routes"), routeJson("/orders", PUBLIC_URL)))), "$.id");
        send(as(owner, json(put(url), routeUpdateJson("/orders", 5, 0))));
        // Rejected changes publish nothing
        send(as(owner, json(put(url), routeUpdateJson("/orders", 9, 0))));
        send(as(owner, delete(url)));
        var created = send(as(owner, json(post("/api/api-keys"), "{\"name\":\"ci\"}")));
        String keyId = read(created, "$.id");
        String hash = Secrets.sha256(read(created, "$.key"));
        send(as(owner, delete("/api/api-keys/" + keyId)));

        // The revocation is sent last by a single thread, so the route events are there once it is
        var revocations = consume(Topics.API_KEY_REVOKED, orgId, 1);
        assertThat(revocations).singleElement().asString()
                .contains("\"keyId\":\"" + keyId + "\"", "\"keyHash\":\"" + hash + "\"");
        assertThat(consume(Topics.ROUTES_CHANGED, orgId, 3)).hasSize(3)
                .allSatisfy(value -> assertThat(value).isEqualTo("{\"orgId\":\"" + orgId + "\"}"));
    }

    /** Reads the whole topic and keeps this organization's values. */
    private static List<String> consume(String topic, String orgId, int expected) {
        Map<String, Object> config = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, UUID.randomUUID().toString(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        var values = new ArrayList<String>();
        try (var consumer = new KafkaConsumer<>(config, new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of(topic));
            long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
            while (values.size() < expected && System.nanoTime() < deadline) {
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(500))) {
                    if (orgId.equals(record.key())) {
                        values.add(record.value());
                    }
                }
            }
        }
        return values;
    }
}
