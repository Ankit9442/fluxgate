package com.fluxgate.userservice.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("fluxgate.auth")
public record AuthProperties(String privateKey, String issuer, String audience, Duration accessTokenTtl,
        Duration refreshTokenTtl, Duration sessionTtl, boolean cookieSecure) {

    @Override
    public String toString() {
        return "AuthProperties[issuer=" + issuer + ", audience=" + audience + "]";
    }
}
