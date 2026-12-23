package com.fluxgate.analyticsservice.usage;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class Retention {

    /** Older events are refused, so an id can be forgotten once it is older than this. */
    public static final Duration MAX_EVENT_AGE = Duration.ofDays(7);
    public static final Duration EVENT_IDS = Duration.ofDays(8);
    public static final Duration STATS = Duration.ofDays(30);

    private final UsageStore store;

    Retention(UsageStore store) {
        this.store = store;
    }

    @Scheduled(initialDelay = 1, fixedDelay = 60, timeUnit = TimeUnit.MINUTES)
    public void purge() {
        var now = Instant.now();
        store.purge(now.minus(EVENT_IDS), now.minus(STATS));
    }
}
