package com.fluxgate.userservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.fluxgate.userservice.ssrf.HostResolver;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Import(AbstractIntegrationTest.FakeDns.class)
abstract class AbstractIntegrationTest {

    static final String PASSWORD = "correct-horse-battery";
    static final String PUBLIC_URL = "https://api.example.com/v1";

    // One container for all test classes; Testcontainers removes it when the JVM exits
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18");

    @ServiceConnection(name = "redis")
    static final GenericContainer<?> redis = new GenericContainer<>("redis:8-alpine").withExposedPorts(6379);

    @ServiceConnection
    static final KafkaContainer kafka = new KafkaContainer("apache/kafka:4.3.2");

    static {
        postgres.start();
        redis.start();
        kafka.start();
    }

    static final String INTERNAL_TOKEN = "test-internal-token-0123456789abcdef";
    static final String ANALYTICS_TOKEN = "test-analytics-token-0123456789abcdef";

    private static final String PRIVATE_KEY = generateKey();

    @DynamicPropertySource
    static void signingKey(DynamicPropertyRegistry registry) {
        registry.add("JWT_PRIVATE_KEY", () -> PRIVATE_KEY);
        registry.add("POSTGRES_PASSWORD", postgres::getPassword);
        registry.add("FLUXGATE_INTERNAL_TOKEN", () -> INTERNAL_TOKEN);
        registry.add("FLUXGATE_ANALYTICS_TOKEN", () -> ANALYTICS_TOKEN);
    }

    @TestConfiguration
    static class FakeDns {

        private static final Map<String, List<String>> ZONE = Map.of(
                "api.example.com", List.of("93.184.215.14"),
                "internal.example.com", List.of("10.0.0.5"),
                "mixed.example.com", List.of("93.184.215.14", "127.0.0.1"));

        @Bean
        @Primary
        HostResolver fakeHostResolver() {
            return host -> {
                var records = ZONE.get(host);
                if (records == null) {
                    throw new UnknownHostException(host);
                }
                var addresses = new ArrayList<InetAddress>();
                for (String record : records) {
                    addresses.add(InetAddress.getByName(record));
                }
                return addresses.toArray(InetAddress[]::new);
            };
        }
    }

    record Account(String email, String accessToken, Cookie refreshCookie) {
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    static String uniqueEmail() {
        return "user-" + UUID.randomUUID() + "@example.com";
    }

    Account signup() throws Exception {
        String email = uniqueEmail();
        var response = send(json(post("/api/auth/signup"),
                "{\"organizationName\":\"Acme\",\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD)));
        assertThat(response.getStatus()).isEqualTo(201);
        return account(email, response);
    }

    Account login(String email) throws Exception {
        var response = send(json(post("/api/auth/login"),
                "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD)));
        assertThat(response.getStatus()).isEqualTo(200);
        return account(email, response);
    }

    Account addMember(Account owner, String role) throws Exception {
        String email = uniqueEmail();
        var response = send(as(owner, json(post("/api/members"),
                "{\"email\":\"%s\",\"password\":\"%s\",\"role\":\"%s\"}".formatted(email, PASSWORD, role))));
        assertThat(response.getStatus()).isEqualTo(201);
        return login(email);
    }

    MockHttpServletResponse send(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn().getResponse();
    }

    static Account account(String email, MockHttpServletResponse response) throws Exception {
        return new Account(email, read(response, "$.accessToken"), response.getCookie("fg_refresh"));
    }

    static MockHttpServletRequestBuilder as(Account account, MockHttpServletRequestBuilder request) {
        return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + account.accessToken());
    }

    static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    static <T> T read(MockHttpServletResponse response, String path) throws Exception {
        return JsonPath.read(response.getContentAsString(), path);
    }

    static String routeJson(String path, String targetUrl) {
        return """
                {"path":"%s","targetUrl":"%s","methods":["GET","POST"],"rateLimitPerMinute":60}"""
                .formatted(path, targetUrl);
    }

    static String routeUpdateJson(String path, int rateLimit, int version) {
        return """
                {"path":"%s","targetUrl":"%s","methods":["GET"],"rateLimitPerMinute":%d,"enabled":true,"version":%d}"""
                .formatted(path, PUBLIC_URL, rateLimit, version);
    }

    /** Starts all calls at the same moment. */
    static <T> List<T> concurrently(List<Callable<T>> calls) throws Exception {
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(calls.size())) {
            var futures = new ArrayList<Future<T>>();
            for (var call : calls) {
                futures.add(executor.submit(() -> {
                    start.await();
                    return call.call();
                }));
            }
            start.countDown();
            var results = new ArrayList<T>();
            for (var future : futures) {
                results.add(future.get());
            }
            return results;
        }
    }

    private static String generateKey() {
        try {
            var generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return Base64.getEncoder().encodeToString(generator.generateKeyPair().getPrivate().getEncoded());
        }
        catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
