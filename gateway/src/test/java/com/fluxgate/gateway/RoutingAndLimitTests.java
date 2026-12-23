package com.fluxgate.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import com.fluxgate.common.events.Topics;
import com.fluxgate.gateway.filter.Hashes;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.test.utils.ContainerTestUtils;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

class RoutingAndLimitTests extends AbstractGatewayTest {

    @DynamicPropertySource
    static void infrastructure(DynamicPropertyRegistry registry) {
        redisAndKafka(registry);
    }

    @Autowired
    StringRedisTemplate redisTemplate;

    @Autowired
    KafkaListenerEndpointRegistry listeners;

    @BeforeEach
    void emptyRedis() {
        redisTemplate.execute((org.springframework.data.redis.core.RedisCallback<Object>) connection -> {
            connection.serverCommands().flushAll();
            return null;
        });
    }

    @Test
    void forwardsToTheTargetWithoutTheApiKeyOrSpoofedHeaders() throws Exception {
        var org = newOrg(route("/orders", targetUrl() + "?fixed=1", 100));

        var response = send(request(org, "/orders/42/items?page=2%203")
                .header("Authorization", "Bearer target-token")
                .header("X-Fluxgate-Internal-Token", "forged")
                .header("X-Internal-User", "forged")
                .header("X-Forwarded-For", "203.0.113.9"));

        assertThat(response.statusCode()).isEqualTo(200);
        var received = Stubs.received.getFirst();
        assertThat(received.uri()).isEqualTo("/api/42/items?fixed=1&page=2%203");
        assertThat(received.headers().get("Authorization")).isEqualTo("Bearer target-token");
        assertThat(received.headers().names()).map(String::toLowerCase)
                .doesNotContain("x-api-key", "x-fluxgate-internal-token", "x-internal-user", "x-forwarded-for");
    }

    @ParameterizedTest
    @ValueSource(strings = { "/orders/%2e%2e/admin", "/orders/a%2Fb", "/orders/a%5Cb", "/orders;v=1", "//orders" })
    void ambiguousPathsAreRejected(String path) throws Exception {
        assertThat(status(request(newOrg(), path))).isEqualTo(400);
        assertThat(Stubs.received).isEmpty();
    }

    @Test
    void routesMatchWholeSegmentsAndAllowedMethodsOnly() throws Exception {
        var org = newOrg(route("/shop", targetUrl() + "/short", 100), route("/shop/orders", targetUrl() + "/long", 100));

        send(request(org, "/shop/orders/1"));
        send(request(org, "/shop/ordersx"));

        assertThat(Stubs.received).extracting(Stubs.Received::uri)
                .containsExactly("/api/long/1", "/api/short/ordersx");
        assertThat(status(request(org, "/shopping"))).isEqualTo(404);
        assertThat(status(request(org, "/shop").DELETE())).isEqualTo(405);
    }

    @Test
    void organizationsOnlyReachTheirOwnRoutes() throws Exception {
        var acme = newOrg(route("/orders", targetUrl() + "/acme", 100));
        var other = newOrg(route("/orders", targetUrl() + "/other", 100),
                route("/secret", targetUrl() + "/secret", 100));

        send(request(acme, "/orders"));
        send(request(other, "/orders"));

        assertThat(Stubs.received).extracting(Stubs.Received::uri).containsExactly("/api/acme", "/api/other");
        assertThat(status(request(acme, "/secret"))).isEqualTo(404);
    }

    @Test
    void missingAndUnknownKeysAreLimitedPerAddressButCachedKeysStillWork() throws Exception {
        var org = newOrg();
        assertThat(status(request(org, "/orders"))).isEqualTo(200);
        assertThat(status(request("/orders"))).isEqualTo(401);

        var guesses = concurrently(30, i -> request("/orders").header("X-API-Key", newKey()));

        assertThat(guesses).filteredOn(r -> r.statusCode() == 401).hasSize(19);
        var limited = guesses.stream().filter(r -> r.statusCode() == 429).toList();
        assertThat(limited).hasSize(11);
        assertThat(limited.getFirst().headers().firstValue("Retry-After")).isPresent();
        int lookups = Stubs.lookups.get();
        assertThat(status(request("/orders").header("X-API-Key", newKey()))).isEqualTo(429);
        assertThat(Stubs.lookups.get()).isEqualTo(lookups);
        assertThat(status(request(org, "/orders"))).isEqualTo(200);
    }

    @Test
    void manyFirstRequestsWithOneValidKeyAreNotCountedAsFailures() {
        var org = newOrg();

        var responses = concurrently(40, i -> request(org, "/orders"));

        assertThat(responses).extracting(HttpResponse::statusCode).containsOnly(200);
    }

    @Test
    void concurrentRequestsCannotExceedTheRateLimit() {
        var org = newOrg(route("/orders", targetUrl(), 5));

        var responses = concurrently(25, i -> request(org, "/orders"));

        assertThat(responses).filteredOn(r -> r.statusCode() == 200).hasSize(5);
        var limited = responses.stream().filter(r -> r.statusCode() == 429).toList();
        assertThat(limited).hasSize(20);
        assertThat(Long.parseLong(limited.getFirst().headers().firstValue("Retry-After").orElseThrow()))
                .isBetween(1L, 12L);
        assertThat(Stubs.received).hasSize(5);
    }

    @Test
    void aRouteChangeAppliesWithoutRestartOnceItsEventArrives() throws Exception {
        var org = newOrg(route("/orders", targetUrl() + "/old", 100));
        send(request(org, "/orders"));
        Stubs.routes.put(org.id().toString(), List.of(route("/orders", targetUrl() + "/new", 100)));
        send(request(org, "/orders"));
        assertThat(Stubs.received).extracting(Stubs.Received::uri).containsExactly("/api/old", "/api/old");

        // Exactly what user-service puts on the topic: plain JSON, no type headers
        publish(Topics.ROUTES_CHANGED, org.id().toString(), "{\"orgId\":\"%s\"}".formatted(org.id()));

        awaitTrue(() -> {
            send(request(org, "/orders"));
            return Stubs.received.getLast().uri().equals("/api/new");
        });
    }

    @Test
    void aRevocationEventStopsACachedKey() throws Exception {
        var org = newOrg();
        String hash = Hashes.sha256(org.key());
        assertThat(status(request(org, "/orders"))).isEqualTo(200);
        Stubs.keys.remove(hash);
        assertThat(status(request(org, "/orders"))).isEqualTo(200);

        publish(Topics.API_KEY_REVOKED, org.id().toString(),
                "{\"orgId\":\"%s\",\"keyId\":\"%s\",\"keyHash\":\"%s\"}".formatted(org.id(), org.keyId(), hash));

        awaitTrue(() -> status(request(org, "/orders")) == 401);
    }

    @Test
    void userServiceOutageLeavesCachedEntriesWorking() throws Exception {
        var cached = newOrg();
        var uncached = newOrg();
        assertThat(status(request(cached, "/orders"))).isEqualTo(200);

        Stubs.userServiceDown = true;

        assertThat(status(request(cached, "/orders"))).isEqualTo(200);
        var refused = send(request(uncached, "/orders"));
        assertThat(refused.statusCode()).isEqualTo(503);
        assertThat(refused.headers().firstValue("Content-Type").orElseThrow()).startsWith("application/problem+json");
    }

    @Test
    void aSlowUserServiceIsCutOffAndThenNotCalled() throws Exception {
        Stubs.userServiceDelay = Duration.ofSeconds(10);
        long started = System.nanoTime();

        assertThat(status(request(newOrg(), "/orders"))).isEqualTo(503);
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(4));

        // Opened by hand rather than through ten slow calls
        var breaker = breakers.circuitBreaker("user-service");
        breaker.transitionToOpenState();
        int lookups = Stubs.lookups.get();
        assertThat(status(request(newOrg(), "/orders"))).isEqualTo(503);
        assertThat(Stubs.lookups.get()).isEqualTo(lookups);
    }

    @Test
    void repeatedServerErrorsOpenTheRoutesCircuit() throws Exception {
        var org = newOrg();
        for (int i = 0; i < 10; i++) {
            assertThat(status(request(org, "/orders/status/500"))).isEqualTo(500);
        }

        assertThat(status(request(org, "/orders"))).isEqualTo(503);
        assertThat(Stubs.received).hasSize(10);
    }

    @Test
    void aTargetThatIsTooSlowGivesAGatewayTimeout() throws Exception {
        assertThat(status(request(newOrg(), "/orders/slow/5000"))).isEqualTo(504);
    }

    @ParameterizedTest
    @ValueSource(strings = { "http://rebound.test:%d", "http://mixed.test:%d", "http://127.0.0.1:%d",
            "http://[::1]:%d" })
    void targetsThatResolveInsideTheNetworkAreBlockedAtConnectTime(String url) throws Exception {
        var org = newOrg(route("/orders", url.formatted(Stubs.target.port()), 100));

        var response = send(request(org, "/orders"));

        assertThat(response.statusCode()).isEqualTo(502);
        assertThat(response.body()).contains("not allowed");
        assertThat(Stubs.received).isEmpty();
    }

    @Test
    void redirectsAreReturnedNotFollowed() throws Exception {
        var response = send(request(newOrg(), "/orders/status/302"));

        assertThat(response.statusCode()).isEqualTo(302);
        assertThat(Stubs.received).hasSize(1);
    }

    interface Check {

        boolean passes() throws Exception;
    }

    private static void awaitTrue(Check check) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (!check.passes()) {
            assertThat(System.nanoTime()).isLessThan(deadline);
            Thread.sleep(200);
        }
    }

    private void publish(String topic, String key, String value) throws Exception {
        for (MessageListenerContainer container : listeners.getListenerContainers()) {
            ContainerTestUtils.waitForAssignment(container, 1);
        }
        Map<String, Object> config = Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers());
        try (var producer = new KafkaProducer<>(config, new StringSerializer(), new StringSerializer())) {
            producer.send(new ProducerRecord<>(topic, key, value)).get();
        }
    }
}
