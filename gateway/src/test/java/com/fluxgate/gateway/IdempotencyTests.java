package com.fluxgate.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.Socket;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;

import com.fluxgate.gateway.idempotency.IdempotencyStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

class IdempotencyTests extends AbstractGatewayTest {

    @DynamicPropertySource
    static void infrastructure(DynamicPropertyRegistry registry) {
        redisAndKafka(registry);
    }

    @Autowired
    IdempotencyStore store;

    @Test
    void theStoredResponseIsReplayed() throws Exception {
        var org = newOrg();
        String key = UUID.randomUUID().toString();

        var first = send(post(org, "/orders", key, "{\"n\":1}"));
        var second = send(post(org, "/orders", key, "{\"n\":1}"));

        assertThat(second.statusCode()).isEqualTo(first.statusCode()).isEqualTo(200);
        assertThat(second.body()).isEqualTo(first.body()).isEqualTo("call-1");
        assertThat(second.headers().firstValue("Idempotency-Replayed")).contains("true");
        assertThat(second.headers().firstValue("X-Target")).contains("yes");
        assertThat(first.headers().firstValue("Set-Cookie")).isPresent();
        assertThat(second.headers().firstValue("Set-Cookie")).isEmpty();
        assertThat(Stubs.received).singleElement().extracting(Stubs.Received::body).isEqualTo("{\"n\":1}");
    }

    @Test
    void aDifferentBodyPathOrAuthorizationIsRefused() throws Exception {
        var org = newOrg();
        String key = UUID.randomUUID().toString();
        send(post(org, "/orders", key, "{\"n\":1}").header("Authorization", "Bearer alice"));

        assertThat(status(post(org, "/orders", key, "{\"n\":2}").header("Authorization", "Bearer alice")))
                .isEqualTo(422);
        assertThat(status(post(org, "/orders/2", key, "{\"n\":1}").header("Authorization", "Bearer alice")))
                .isEqualTo(422);
        assertThat(status(post(org, "/orders", key, "{\"n\":1}").header("Authorization", "Bearer bob")))
                .isEqualTo(422);
        assertThat(status(post(org, "/orders", key, "{\"n\":1}"))).isEqualTo(422);
        assertThat(Stubs.received).hasSize(1);
    }

    @Test
    void aDifferentCookieIsRefused() throws Exception {
        var org = newOrg();
        String key = UUID.randomUUID().toString();
        send(post(org, "/orders", key, "{}").header("Cookie", "session=alice"));

        assertThat(status(post(org, "/orders", key, "{}").header("Cookie", "session=bob"))).isEqualTo(422);
        assertThat(status(post(org, "/orders", key, "{}"))).isEqualTo(422);
        assertThat(status(post(org, "/orders", key, "{}").header("Cookie", "session=alice"))).isEqualTo(200);
        assertThat(Stubs.received).hasSize(1);
    }

    @Test
    void organizationsDoNotShareKeys() throws Exception {
        String key = UUID.randomUUID().toString();

        assertThat(status(post(newOrg(), "/orders", key, "{}"))).isEqualTo(200);
        assertThat(status(post(newOrg(), "/orders", key, "{}"))).isEqualTo(200);
        assertThat(Stubs.received).hasSize(2);
    }

    @Test
    void concurrentDuplicatesReachTheTargetOnce() {
        var org = newOrg();
        String key = UUID.randomUUID().toString();

        var responses = concurrently(15, i -> post(org, "/orders/slow/500", key, "{}"));

        assertThat(responses).filteredOn(r -> r.statusCode() == 200).hasSize(1);
        assertThat(responses).filteredOn(r -> r.statusCode() == 409).hasSize(14);
        assertThat(Stubs.received).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(ints = { 500, 502, 503, 401, 403, 408, 409, 425, 429 })
    void retryableAnswersReleaseTheClaim(int code) throws Exception {
        var org = newOrg();
        String key = UUID.randomUUID().toString();

        assertThat(status(post(org, "/orders/status/" + code, key, "{}"))).isEqualTo(code);
        assertThat(status(post(org, "/orders/status/" + code, key, "{}"))).isEqualTo(code);

        assertThat(Stubs.received).hasSize(2);
    }

    @Test
    void otherClientErrorsAreStored() throws Exception {
        var org = newOrg();
        String key = UUID.randomUUID().toString();

        assertThat(status(post(org, "/orders/status/404", key, "{}"))).isEqualTo(404);
        assertThat(status(post(org, "/orders/status/404", key, "{}"))).isEqualTo(404);

        assertThat(Stubs.received).hasSize(1);
    }

    @Test
    void aTimeoutAfterSendingKeepsTheClaimUntilTheLeaseExpires() throws Exception {
        var org = newOrg();
        String key = UUID.randomUUID().toString();

        assertThat(status(post(org, "/orders/slow/5000", key, "{}"))).isEqualTo(504);
        assertThat(status(post(org, "/orders/slow/5000", key, "{}"))).isEqualTo(409);
        assertThat(Stubs.received).hasSize(1);

        Thread.sleep(1500);
        assertThat(status(post(org, "/orders/slow/5000", key, "{}"))).isEqualTo(504);
        assertThat(Stubs.received).hasSize(2);
    }

    @Test
    void theLeaseIsRenewedWhileTheRequestIsInFlight() throws Exception {
        var org = newOrg();
        String key = UUID.randomUUID().toString();
        var first = client.sendAsync(post(org, "/orders/slow/2500", key, "{}").build(),
                HttpResponse.BodyHandlers.ofString());

        // Well past the one second lease
        Thread.sleep(1900);
        assertThat(status(post(org, "/orders/slow/2500", key, "{}"))).isEqualTo(409);

        assertThat(first.join().statusCode()).isEqualTo(200);
        assertThat(Stubs.received).hasSize(1);
    }

    @Test
    void anAbandonedClaimExpires() throws Exception {
        var org = newOrg();
        String key = UUID.randomUUID().toString();
        // What a gateway that crashed mid-request leaves behind: a claim nobody renews
        store.claim(IdempotencyStore.key(org.id(), key), "from-a-crashed-gateway").block(Duration.ofSeconds(2));

        assertThat(status(post(org, "/orders", key, "{}"))).isEqualTo(422);
        Thread.sleep(1500);
        assertThat(status(post(org, "/orders", key, "{}"))).isEqualTo(200);
    }

    @Test
    void aClientDisconnectDoesNotStopTheUpstreamCall() throws Exception {
        var org = newOrg();
        String key = UUID.randomUUID().toString();
        try (var socket = new Socket("localhost", port)) {
            socket.getOutputStream().write(("POST /orders/slow/1500 HTTP/1.1\r\nHost: localhost\r\nX-API-Key: "
                    + org.key() + "\r\nIdempotency-Key: " + key + "\r\nContent-Type: application/json\r\n"
                    + "Content-Length: 2\r\n\r\n{}").getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            for (int i = 0; i < 100 && Stubs.received.isEmpty(); i++) {
                Thread.sleep(20);
            }
            assertThat(Stubs.received).hasSize(1);
        }
        Thread.sleep(2500);

        var retry = send(post(org, "/orders/slow/1500", key, "{}"));

        assertThat(retry.statusCode()).isEqualTo(200);
        assertThat(retry.body()).isEqualTo("call-1");
        assertThat(retry.headers().firstValue("Idempotency-Replayed")).contains("true");
        assertThat(Stubs.received).hasSize(1);
    }

    @Test
    void aResponseTooLargeToStoreArrivesInFullAndIsNeverRepeated() throws Exception {
        var org = newOrg();
        String key = UUID.randomUUID().toString();

        var first = send(post(org, "/orders/big", key, "{}"));
        var second = send(post(org, "/orders/big", key, "{}"));

        assertThat(first.statusCode()).isEqualTo(200);
        assertThat(first.body()).hasSize(50_000);
        assertThat(second.statusCode()).isEqualTo(409);
        assertThat(second.body()).contains("too large");
        assertThat(Stubs.received).hasSize(1);
    }

    @Test
    void aRequestBodyOverTheLimitIsRefused() throws Exception {
        var org = newOrg();

        assertThat(status(post(org, "/orders", "big", "x".repeat(9000)))).isEqualTo(413);
        assertThat(Stubs.received).isEmpty();
    }

    @Test
    void aRequestThatWasNeverSentReleasesTheClaim() throws Exception {
        var org = newOrg(route("/orders", "http://localhost:" + closedPort(), 100));
        String key = UUID.randomUUID().toString();

        assertThat(status(post(org, "/orders", key, "{}"))).isEqualTo(502);
        assertThat(status(post(org, "/orders", key, "{}"))).isEqualTo(502);
    }
}
