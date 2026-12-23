package com.fluxgate.analyticsservice.usage;

import java.time.Duration;
import java.time.Instant;

import com.fluxgate.common.events.UsageEvent;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.stereotype.Component;

/** Turns a record's bytes into an event that is safe to count. */
@Component
class UsageEventReader {

    /** How far ahead of this service's clock a gateway's may be. */
    static final Duration MAX_AHEAD = Duration.ofMinutes(5);

    private final JsonMapper json;

    UsageEventReader(JsonMapper json) {
        this.json = json;
    }

    UsageEvent read(byte[] value) {
        if (value == null) {
            throw new InvalidUsageEventException("Empty record");
        }
        UsageEvent event;
        try {
            event = json.readValue(value, UsageEvent.class);
        }
        catch (JacksonException ex) {
            throw new InvalidUsageEventException("Not a usage event", ex);
        }
        if (event == null || event.eventId() == null || event.orgId() == null || event.keyId() == null
                || event.routeId() == null || event.method() == null || event.occurredAt() == null) {
            throw new InvalidUsageEventException("A field is missing");
        }
        if (event.status() < 100 || event.status() > 599 || event.latencyMs() < 0
                || event.method().isBlank() || event.method().length() > 16) {
            throw new InvalidUsageEventException("A field is out of range");
        }
        var now = Instant.now();
        if (event.occurredAt().isAfter(now.plus(MAX_AHEAD))) {
            throw new InvalidUsageEventException("Dated in the future");
        }
        if (event.occurredAt().isBefore(now.minus(Retention.MAX_EVENT_AGE))) {
            throw new InvalidUsageEventException("Too old to deduplicate");
        }
        return event;
    }
}
