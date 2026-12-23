package com.fluxgate.common.events;

import java.time.Instant;
import java.util.UUID;

/**
 * One request that went through the gateway. It deliberately carries no API key, header, body,
 * query string or path.
 */
public record UsageEvent(UUID eventId, UUID orgId, UUID keyId, UUID routeId, String method, int status,
        long latencyMs, Instant occurredAt) {
}
