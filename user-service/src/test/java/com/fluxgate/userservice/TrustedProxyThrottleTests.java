package com.fluxgate.userservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import org.junit.jupiter.api.Test;

import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = "fluxgate.trusted-proxy=10.9.0.2")
class TrustedProxyThrottleTests extends AbstractIntegrationTest {

    private static final String PROXY = "10.9.0.2";

    @Test
    void clientsBehindTheProxyAreLimitedSeparately() throws Exception {
        String email = uniqueEmail();
        for (int i = 0; i < 5; i++) {
            assertThat(attempt(email, PROXY, "203.0.113.1")).isEqualTo(401);
        }

        assertThat(attempt(email, PROXY, "203.0.113.1")).isEqualTo(429);
        assertThat(attempt(email, PROXY, "203.0.113.2")).isEqualTo(401);
    }

    @Test
    void anyoneButTheProxyCannotEscapeByRotatingTheHeader() throws Exception {
        String email = uniqueEmail();
        for (int i = 0; i < 5; i++) {
            assertThat(attempt(email, "10.9.0.3", "203.0.113." + i)).isEqualTo(401);
        }

        assertThat(attempt(email, "10.9.0.3", "203.0.113.99")).isEqualTo(429);
    }

    @Test
    void aListOfAddressesIsNotBelieved() throws Exception {
        String email = uniqueEmail();
        for (int i = 0; i < 5; i++) {
            assertThat(attempt(email, PROXY, "203.0.113." + i + ", 198.51.100.1")).isEqualTo(401);
        }

        assertThat(attempt(email, PROXY, "203.0.113.99, 198.51.100.1")).isEqualTo(429);
    }

    private int attempt(String email, String peer, String forwardedFor) throws Exception {
        String body = "{\"email\":\"%s\",\"password\":\"wrong-password\"}".formatted(email);
        return send(json(post("/api/auth/login"), body)
                .header("X-Forwarded-For", forwardedFor)
                .with(request -> {
                    request.setRemoteAddr(peer);
                    return request;
                })).getStatus();
    }
}
