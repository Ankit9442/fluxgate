package com.fluxgate.analyticsservice;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import com.fluxgate.common.events.UsageEvent;
import com.fluxgate.common.internal.InternalApi;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public abstract class AbstractAnalyticsTest {

    protected static final String STATUS_TOKEN = "test-analytics-token-0123456789abcdef";

    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18");

    @ServiceConnection
    protected static final KafkaContainer kafka = new KafkaContainer("apache/kafka:4.3.2");

    static {
        postgres.start();
        kafka.start();
    }

    /** A stand-in user-service: its published keys and its user-status endpoint. */
    protected static final RSAKey signingKey = key();
    protected static final Set<String> removedUsers = ConcurrentHashMap.newKeySet();
    protected static volatile boolean userStatusDown;
    private static final HttpServer userService = userService();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("FLUXGATE_ANALYTICS_TOKEN", () -> STATUS_TOKEN);
        registry.add("POSTGRES_PASSWORD", postgres::getPassword);
        registry.add("USER_SERVICE_URL", () -> "http://127.0.0.1:" + userService.getAddress().getPort());
    }

    private static final HttpClient client = HttpClient.newHttpClient();

    @LocalServerPort
    protected int port;

    @Autowired
    protected JdbcTemplate jdbc;

    protected static String token(UUID orgId, UUID userId) {
        return token(signingKey, orgId, userId, claims -> { });
    }

    protected static String token(RSAKey key, UUID orgId, UUID userId, Consumer<JWTClaimsSet.Builder> change) {
        var claims = new JWTClaimsSet.Builder()
                .issuer("fluxgate-user-service")
                .audience("fluxgate")
                .subject(userId.toString())
                .claim("org", orgId.toString())
                .issueTime(new Date())
                .expirationTime(Date.from(Instant.now().plusSeconds(300)));
        change.accept(claims);
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(),
                claims.build());
        try {
            jwt.sign(new RSASSASigner(key));
        }
        catch (JOSEException ex) {
            throw new IllegalStateException(ex);
        }
        return jwt.serialize();
    }

    protected HttpResponse<String> get(String path, String token) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    protected static UsageEvent event(UUID orgId, UUID routeId, int status, long latencyMs, Instant at) {
        return new UsageEvent(UUID.randomUUID(), orgId, UUID.randomUUID(), routeId, "GET", status, latencyMs, at);
    }

    protected long requests(UUID orgId) {
        return jdbc.queryForObject(
                "select coalesce(sum(requests), 0) from route_minute_stats where org_id = ?", Long.class, orgId);
    }

    protected static RSAKey key() {
        try {
            return new RSAKeyGenerator(2048).keyID(UUID.randomUUID().toString()).generate();
        }
        catch (JOSEException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static HttpServer userService() {
        try {
            var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", exchange -> {
                String path = exchange.getRequestURI().getPath();
                int status = 200;
                String body;
                if (path.equals("/.well-known/jwks.json")) {
                    body = new JWKSet(signingKey.toPublicJWK()).toString();
                }
                else if (!STATUS_TOKEN.equals(exchange.getRequestHeaders().getFirst(InternalApi.TOKEN_HEADER))) {
                    status = 401;
                    body = "{}";
                }
                else {
                    status = userStatusDown ? 503 : 200;
                    String userId = List.of(path.split("/")).getLast();
                    body = "{\"active\":" + !removedUsers.contains(userId) + "}";
                }
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
                exchange.close();
            });
            server.start();
            return server;
        }
        catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }
}
