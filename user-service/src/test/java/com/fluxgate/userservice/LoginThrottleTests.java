package com.fluxgate.userservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.Collections;
import java.util.concurrent.Callable;

import org.junit.jupiter.api.Test;

import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletResponse;

class LoginThrottleTests extends AbstractIntegrationTest {

    @Test
    void fiveFailuresBlockThatEmailAndAddressOnly() throws Exception {
        var owner = signup();
        for (int i = 0; i < 5; i++) {
            assertThat(attempt(owner.email(), "wrong-password", "10.0.0.1").getStatus()).isEqualTo(401);
        }

        var blocked = attempt(owner.email(), PASSWORD, "10.0.0.1");

        assertThat(blocked.getStatus()).isEqualTo(429);
        assertThat(Long.parseLong(blocked.getHeader(HttpHeaders.RETRY_AFTER))).isBetween(1L, 900L);
        assertThat(attempt(owner.email(), PASSWORD, "10.0.0.2").getStatus()).isEqualTo(200);
    }

    @Test
    void twentyFailuresBlockTheEmailFromEveryAddress() throws Exception {
        var owner = signup();
        for (int i = 0; i < 20; i++) {
            assertThat(attempt(owner.email(), "wrong-password", "10.1.0." + i).getStatus()).isEqualTo(401);
        }

        assertThat(attempt(owner.email(), PASSWORD, "10.1.1.1").getStatus()).isEqualTo(429);
    }

    @Test
    void aForgedForwardedHeaderDoesNotChangeTheAddress() throws Exception {
        String email = uniqueEmail();
        for (int i = 0; i < 5; i++) {
            attempt(email, "wrong-password", "10.2.0.1");
        }

        for (int i = 0; i < 3; i++) {
            var forged = send(json(post("/api/auth/login"), credentials(email, "wrong-password"))
                    .header("X-Forwarded-For", "203.0.113." + i)
                    .with(request -> {
                        request.setRemoteAddr("10.2.0.1");
                        return request;
                    }));

            assertThat(forged.getStatus()).isEqualTo(429);
        }
    }

    @Test
    void successfulLoginsAreNotCounted() throws Exception {
        var owner = signup();
        for (int i = 0; i < 25; i++) {
            assertThat(attempt(owner.email(), PASSWORD, "10.3.0.1").getStatus()).isEqualTo(200);
        }
    }

    @Test
    void parallelGuessesCannotPassTheLimit() throws Exception {
        String email = uniqueEmail();
        Callable<Integer> guess = () -> attempt(email, "wrong-password", "10.4.0.1").getStatus();

        var statuses = concurrently(Collections.nCopies(12, guess));

        assertThat(statuses).filteredOn(status -> status == 401).hasSize(5);
        assertThat(statuses).filteredOn(status -> status == 429).hasSize(7);
    }

    private MockHttpServletResponse attempt(String email, String password, String address) throws Exception {
        return send(json(post("/api/auth/login"), credentials(email, password)).with(request -> {
            request.setRemoteAddr(address);
            return request;
        }));
    }

    private static String credentials(String email, String password) {
        return "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password);
    }
}
