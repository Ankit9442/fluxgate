package com.fluxgate.analyticsservice.usage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import com.fluxgate.analyticsservice.AbstractAnalyticsTest;
import com.fluxgate.common.events.Topics;
import com.fluxgate.common.events.UsageEvent;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaTemplate;

class IngestionTests extends AbstractAnalyticsTest {

    private static final Duration PATIENCE = Duration.ofSeconds(60);

    @Autowired
    KafkaTemplate<Object, Object> kafkaTemplate;

    @Autowired
    KafkaListenerEndpointRegistry listeners;

    @Autowired
    JsonMapper json;

    @Autowired
    UsageStore store;

    @Autowired
    Retention retention;

    @Test
    void anEventRepeatedWithinABatchOrInALaterOneIsCountedOnce() {
        var event = event(UUID.randomUUID(), UUID.randomUUID(), 200, 10, Instant.now());

        store.record(List.of(event, event));
        store.record(List.of(event));

        assertThat(requests(event.orgId())).isEqualTo(1);
    }

    @Test
    void eventsKafkaDeliversAgainAreNotCountedTwice() throws Exception {
        UUID org = UUID.randomUUID();
        UUID route = UUID.randomUUID();
        var events = List.of(event(org, route, 200, 10, Instant.now()), event(org, route, 500, 20, Instant.now()));
        events.forEach(event -> send(org, bytes(event)));
        await().atMost(PATIENCE).until(() -> requests(org) == 2);

        rewindConsumer();
        // Read after the rewound records, as it has the same key
        send(org, bytes(event(org, route, 200, 10, Instant.now())));

        await().atMost(PATIENCE).until(() -> requests(org) >= 3);
        assertThat(requests(org)).isEqualTo(3);
    }

    @Test
    void aFailedTransactionLeavesNoTrace() {
        var event = event(UUID.randomUUID(), UUID.randomUUID(), 200, 10, Instant.now());

        try (var failure = failingInserts(event.routeId(), "P0001")) {
            assertThatThrownBy(() -> store.record(List.of(event))).hasMessageContaining("test failure");
        }
        assertThat(marked(event)).isFalse();

        store.record(List.of(event));
        assertThat(requests(event.orgId())).isEqualTo(1);
    }

    @Test
    void onlyTheBadRecordsOfABatchAreDeadLettered() {
        UUID org = UUID.randomUUID();
        UUID route = UUID.randomUUID();
        var garbage = "not json".getBytes(StandardCharsets.UTF_8);
        var future = bytes(event(org, route, 200, 10, Instant.now().plus(10, ChronoUnit.MINUTES)));
        var old = bytes(event(org, route, 200, 10, Instant.now().minus(8, ChronoUnit.DAYS)));
        var incomplete = "{\"orgId\":\"%s\"}".formatted(org).getBytes(StandardCharsets.UTF_8);
        var slightlyAhead = event(org, route, 200, 10, Instant.now().plus(1, ChronoUnit.MINUTES));

        for (byte[] value : List.of(bytes(event(org, route, 200, 10, Instant.now())), garbage, future,
                bytes(slightlyAhead), old, incomplete, bytes(event(org, route, 200, 10, Instant.now())))) {
            send(org, value);
        }

        await().atMost(PATIENCE).until(() -> requests(org) == 3);
        assertThat(deadLetters(org, 4)).containsExactly(text(garbage), text(future), text(old), text(incomplete));
    }

    @Test
    void aRecordTheDatabaseRefusesIsDeadLetteredAlone() {
        UUID org = UUID.randomUUID();
        UUID route = UUID.randomUUID();
        var refused = event(org, UUID.randomUUID(), 200, 10, Instant.now());

        try (var failure = failingInserts(refused.routeId(), "P0001")) {
            send(org, bytes(event(org, route, 200, 10, Instant.now())));
            send(org, bytes(refused));
            send(org, bytes(event(org, route, 200, 10, Instant.now())));

            await().atMost(PATIENCE).until(() -> requests(org) == 2);
            assertThat(deadLetters(org, 1)).containsExactly(text(bytes(refused)));
        }
        assertThat(marked(refused)).isFalse();
    }

    @Test
    void aTemporaryDatabaseFailureIsRetriedAndNeverDeadLettered() {
        var event = event(UUID.randomUUID(), UUID.randomUUID(), 200, 10, Instant.now());

        // 40001 is a serialization failure, which Spring classes as transient
        try (var failure = failingInserts(event.routeId(), "40001")) {
            send(event.orgId(), bytes(event));
            // Long enough for more than the three attempts a bad record gets
            await().pollDelay(Duration.ofSeconds(10)).atMost(Duration.ofSeconds(11)).until(() -> true);
            assertThat(requests(event.orgId())).isZero();
        }

        await().atMost(PATIENCE).until(() -> requests(event.orgId()) == 1);
        assertThat(deadLetters(event.orgId(), 0)).isEmpty();
    }

    @Test
    void oldIdsAndStatisticsArePurged() {
        UUID org = UUID.randomUUID();
        var kept = event(org, UUID.randomUUID(), 200, 10, Instant.now());
        var expired = event(org, UUID.randomUUID(), 200, 10, Instant.now().minus(31, ChronoUnit.DAYS));
        store.record(List.of(kept, expired));
        jdbc.update("update processed_events set processed_at = now() - interval '9 days' where event_id = ?",
                expired.eventId());

        retention.purge();

        assertThat(marked(kept)).isTrue();
        assertThat(marked(expired)).isFalse();
        assertThat(requests(org)).isEqualTo(1);
    }

    private boolean marked(UsageEvent event) {
        return jdbc.queryForObject("select count(*) from processed_events where event_id = ?", Long.class,
                event.eventId()) == 1;
    }

    private interface Failure extends AutoCloseable {
        @Override
        void close();
    }

    /** Makes the database refuse statistics for one route, after the event id has been inserted. */
    private Failure failingInserts(UUID routeId, String sqlState) {
        String name = "fail_" + routeId.toString().replace("-", "");
        jdbc.execute("create function analytics.%s() returns trigger language plpgsql as ".formatted(name)
                + "$$ begin raise exception 'test failure' using errcode = '%s'; end $$".formatted(sqlState));
        jdbc.execute("create trigger %s before insert on analytics.route_minute_stats for each row ".formatted(name)
                + "when (new.route_id = '%s') execute function analytics.%s()".formatted(routeId, name));
        return () -> jdbc.execute("drop function analytics.%s() cascade".formatted(name));
    }

    private byte[] bytes(UsageEvent event) {
        return json.writeValueAsBytes(event);
    }

    private static String text(byte[] value) {
        return new String(value, StandardCharsets.UTF_8);
    }

    private void send(UUID org, byte[] value) {
        kafkaTemplate.send(Topics.USAGE, org.toString(), value).join();
    }

    private void rewindConsumer() throws Exception {
        var container = listeners.getListenerContainers().iterator().next();
        container.stop();
        try (var admin = Admin.create(Map.<String, Object>of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG,
                kafka.getBootstrapServers()))) {
            var rewound = admin.listConsumerGroupOffsets("analytics-service")
                    .partitionsToOffsetAndMetadata().get().keySet().stream()
                    .collect(Collectors.toMap(partition -> partition, partition -> new OffsetAndMetadata(0)));
            await().atMost(PATIENCE).ignoreExceptions().until(() -> {
                admin.alterConsumerGroupOffsets("analytics-service", rewound).all().get();
                return true;
            });
        }
        finally {
            container.start();
        }
    }

    /** The organization's dead letters, waiting a little longer for any that should not be there. */
    private List<String> deadLetters(UUID org, int expected) {
        var found = new ArrayList<String>();
        Map<String, Object> config = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        try (var consumer = new KafkaConsumer<>(config, new StringDeserializer(), new ByteArrayDeserializer())) {
            consumer.subscribe(List.of(Topics.USAGE_DEAD_LETTER));
            long deadline = System.nanoTime() + PATIENCE.toNanos();
            long settled = 0;
            while (System.nanoTime() < deadline && (settled == 0 || System.nanoTime() < settled)) {
                for (var record : consumer.poll(Duration.ofMillis(200))) {
                    if (org.toString().equals(record.key())) {
                        found.add(text(record.value()));
                    }
                }
                if (settled == 0 && found.size() >= expected) {
                    settled = System.nanoTime() + Duration.ofSeconds(3).toNanos();
                }
            }
        }
        return found;
    }
}
