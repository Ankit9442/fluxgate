package com.fluxgate.analyticsservice.config;

import java.net.URI;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("fluxgate.analytics")
public record AnalyticsProperties(URI userServiceUrl, String issuer, String audience, String userStatusToken) {

    public AnalyticsProperties {
        // An unset variable can arrive here as the unresolved placeholder
        if (userStatusToken == null || userStatusToken.length() < 32 || userStatusToken.startsWith("${")) {
            throw new IllegalStateException("FLUXGATE_ANALYTICS_TOKEN must be set to at least 32 characters");
        }
    }

    @Override
    public String toString() {
        return "AnalyticsProperties[userServiceUrl=" + userServiceUrl + "]";
    }
}
