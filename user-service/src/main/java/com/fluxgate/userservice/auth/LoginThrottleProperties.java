package com.fluxgate.userservice.auth;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("fluxgate.login-throttle")
public record LoginThrottleProperties(int maxPerEmailAndIp, int maxPerEmail, Duration window) {
}
