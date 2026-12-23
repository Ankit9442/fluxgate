package com.fluxgate.analyticsservice.query;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class AnalyticsDtos {

    private AnalyticsDtos() {
    }

    /** errorRate is server errors divided by requests. Everything is 0 where there was nothing. */
    public record Stats(long requests, long clientErrors, long serverErrors, long rateLimited, double errorRate,
            long p50Ms, long p95Ms, long p99Ms) {
    }

    public record RouteStats(UUID routeId, Stats stats) {
    }

    public record Summary(Instant from, Instant to, Stats totals, List<RouteStats> routes) {
    }

    public record Route(Instant from, Instant to, UUID routeId, Stats stats) {
    }

    public record Point(Instant start, Stats stats) {
    }

    public record Timeseries(Instant from, Instant to, String interval, List<Point> points) {
    }
}
