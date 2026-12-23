package com.fluxgate.analyticsservice.security;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.ServerSocket;
import java.net.URI;

import com.fluxgate.analyticsservice.config.AnalyticsProperties;
import org.junit.jupiter.api.Test;

class JwtDecoderTest {

    @Test
    void unreachableKeysAreAnOutageNotABadToken() throws Exception {
        int closedPort;
        try (var socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }
        var decoder = new SecurityConfig().jwtDecoder(new AnalyticsProperties(
                URI.create("http://127.0.0.1:" + closedPort), "issuer", "audience", "x".repeat(32)));
        // {"alg":"RS256","kid":"k"} . {"sub":"s"} . signature
        String token = "eyJhbGciOiJSUzI1NiIsImtpZCI6ImsifQ.eyJzdWIiOiJzIn0.c2ln";

        assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(UserCheckUnavailableException.class);
    }
}
