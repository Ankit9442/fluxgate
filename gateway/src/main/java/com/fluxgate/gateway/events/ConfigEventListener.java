package com.fluxgate.gateway.events;

import java.time.Duration;

import com.fluxgate.common.events.ApiKeyRevoked;
import com.fluxgate.common.events.RoutesChanged;
import com.fluxgate.common.events.Topics;
import com.fluxgate.gateway.cache.KeyCache;
import com.fluxgate.gateway.cache.RouteCache;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** Drops cached entries when user-service reports a change. Runs on Kafka threads, so may block. */
@Component
class ConfigEventListener {

    private static final Duration DEADLINE = Duration.ofSeconds(2);

    private final KeyCache keys;
    private final RouteCache routes;

    ConfigEventListener(KeyCache keys, RouteCache routes) {
        this.keys = keys;
        this.routes = routes;
    }

    @KafkaListener(topics = Topics.ROUTES_CHANGED,
            properties = "spring.json.value.default.type=com.fluxgate.common.events.RoutesChanged")
    void routesChanged(RoutesChanged event) {
        routes.invalidate(event.orgId()).block(DEADLINE);
    }

    @KafkaListener(topics = Topics.API_KEY_REVOKED,
            properties = "spring.json.value.default.type=com.fluxgate.common.events.ApiKeyRevoked")
    void apiKeyRevoked(ApiKeyRevoked event) {
        keys.revoke(event.keyHash()).block(DEADLINE);
    }
}
