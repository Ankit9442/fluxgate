package com.fluxgate.gateway.config;

import java.net.URI;
import java.time.Duration;
import java.util.Set;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

@ConfigurationProperties("fluxgate.gateway")
public record GatewayProperties(URI userServiceUrl, String internalToken, Set<String> allowedHosts,
        Duration userServiceTimeout, Duration cacheTtl, Duration unknownKeyTtl, Duration redisTimeout,
        int authFailureLimit, Duration authFailureWindow, Duration idempotencyLease, Duration idempotencyTtl,
        Duration idempotencyBodyTimeout, DataSize maxRequestBody, DataSize maxStoredResponse,
        int usageBuffer) {

    public GatewayProperties {
        // An unset variable can arrive here as the unresolved placeholder
        if (internalToken == null || internalToken.isBlank() || internalToken.length() < 32
                || internalToken.startsWith("${")) {
            throw new IllegalStateException("FLUXGATE_INTERNAL_TOKEN must be set to at least 32 characters");
        }
        allowedHosts = allowedHosts == null ? Set.of() : allowedHosts;
    }

    @Override
    public String toString() {
        return "GatewayProperties[userServiceUrl=" + userServiceUrl + "]";
    }
}
