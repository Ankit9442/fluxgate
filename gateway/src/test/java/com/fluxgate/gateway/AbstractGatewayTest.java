package com.fluxgate.gateway;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;

import com.fluxgate.common.events.Topics;
import com.fluxgate.common.internal.ApiKeyIdentity;
import com.fluxgate.common.internal.OrgRoute;
import com.fluxgate.gateway.filter.Hashes;
import com.fluxgate.gateway.ssrf.HostResolver;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.apache.kafka.clients.admin.NewTopic;
import org.junit.jupiter.api.BeforeEach;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.kafka.KafkaContainer;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Subclasses say where Redis and Kafka are, so that one can be left unreachable. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(AbstractGatewayTest.TestBeans.class)
abstract class AbstractGatewayTest {

    static final GenericContainer<?> redis = new GenericContainer<>("redis:8-alpine").withExposedPorts(6379);
    static final KafkaContainer kafka = new KafkaContainer("apache/kafka:4.3.2");

    static {
        redis.start();
        kafka.start();
    }

    @DynamicPropertySource
    static void stubs(DynamicPropertyRegistry registry) {
        registry.add("FLUXGATE_INTERNAL_TOKEN", () -> Stubs.TOKEN);
        registry.add("USER_SERVICE_URL", () -> "http://127.0.0.1:" + Stubs.userService.port());
        registry.add("SSRF_ALLOWED_HOSTS", () -> "localhost");
        registry.add("fluxgate.gateway.user-service-timeout", () -> "1s");
        registry.add("fluxgate.gateway.idempotency-lease", () -> "1s");
        registry.add("fluxgate.gateway.max-request-body", () -> "8KB");
        registry.add("fluxgate.gateway.max-stored-response", () -> "10KB");
        registry.add("spring.cloud.gateway.server.webflux.httpclient.response-timeout", () -> "3s");
    }

    static void redisAndKafka(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
        registry.add("spring.kafka.bootstrap-servers", kafka::getBootstrapServers);
    }

    static int closedPort() {
        try (var socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
        catch (java.io.IOException ex) {
            throw new java.io.UncheckedIOException(ex);
        }
    }

    @TestConfiguration
    static class TestBeans {

        /** Every name leads to loopback, so only the allow-list can let a connection through. */
        @Bean
        @Primary
        HostResolver fakeDns() {
            return host -> switch (host) {
                case "localhost", "rebound.test" -> new InetAddress[] { InetAddress.getByName("127.0.0.1") };
                case "mixed.test" -> new InetAddress[] { InetAddress.getByName("93.184.215.14"),
                        InetAddress.getByName("127.0.0.1") };
                default -> throw new UnknownHostException(host);
            };
        }

        @Bean
        NewTopic routesTopic() {
            return new NewTopic(Topics.ROUTES_CHANGED, 1, (short) 1);
        }

        @Bean
        NewTopic revocationTopic() {
            return new NewTopic(Topics.API_KEY_REVOKED, 1, (short) 1);
        }
    }

    record Org(UUID id, UUID keyId, String key) {
    }

    static final HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

    @LocalServerPort
    int port;

    @Autowired
    CircuitBreakerRegistry breakers;

    @BeforeEach
    void resetStubs() {
        Stubs.reset();
        breakers.getAllCircuitBreakers().forEach(CircuitBreaker::reset);
    }

    static String newKey() {
        return "fg_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12) + "_"
                + (UUID.randomUUID().toString() + UUID.randomUUID()).replace("-", "").substring(0, 43);
    }

    static String targetUrl() {
        return "http://localhost:" + Stubs.target.port() + "/api";
    }

    static OrgRoute route(String path, String targetUrl, int rateLimit) {
        return new OrgRoute(UUID.randomUUID(), path, targetUrl, Set.of("GET", "POST"), rateLimit);
    }

    /** An organization with one key and, unless others are given, one route at /orders. */
    static Org newOrg(OrgRoute... routes) {
        var org = new Org(UUID.randomUUID(), UUID.randomUUID(), newKey());
        Stubs.keys.put(Hashes.sha256(org.key()), new ApiKeyIdentity(org.keyId(), org.id()));
        Stubs.routes.put(org.id().toString(),
                routes.length == 0 ? List.of(route("/orders", targetUrl(), 1000)) : List.of(routes));
        return org;
    }

    HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
    }

    HttpRequest.Builder request(Org org, String path) {
        return request(path).header("X-API-Key", org.key());
    }

    HttpRequest.Builder post(Org org, String path, String idempotencyKey, String body) {
        return request(org, path).header("Idempotency-Key", idempotencyKey)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));
    }

    static HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    static int status(HttpRequest.Builder request) throws Exception {
        return send(request).statusCode();
    }

    static List<HttpResponse<String>> concurrently(int count, java.util.function.IntFunction<HttpRequest.Builder> call) {
        var futures = IntStream.range(0, count)
                .mapToObj(i -> client.sendAsync(call.apply(i).build(), HttpResponse.BodyHandlers.ofString()))
                .toList();
        CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
        var responses = new ArrayList<HttpResponse<String>>();
        futures.forEach(future -> responses.add(future.join()));
        return responses;
    }
}
