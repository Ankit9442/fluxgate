package com.fluxgate.analyticsservice.query;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import com.fluxgate.analyticsservice.usage.Retention;
import com.fluxgate.analyticsservice.web.ApiException;

import org.springframework.stereotype.Service;

/** Periods are whole minutes: from is rounded down and to is rounded up. */
@Service
class AnalyticsService {

    static final int MAX_POINTS = 1000;
    private static final Pattern INTERVAL = Pattern.compile("([0-9]{1,4})([mhd])");

    /** Used when no interval is given: the finest that keeps a chart readable. */
    private static final List<Duration> DEFAULT_INTERVALS = List.of(Duration.ofMinutes(1), Duration.ofMinutes(5),
            Duration.ofMinutes(15), Duration.ofHours(1), Duration.ofHours(6), Duration.ofDays(1));
    private static final int DEFAULT_POINTS = 200;

    private record Period(Instant from, Instant to) {
    }

    private final StatsRepository stats;

    AnalyticsService(StatsRepository stats) {
        this.stats = stats;
    }

    AnalyticsDtos.Summary summary(UUID orgId, Instant from, Instant to) {
        var period = period(from, to);
        var total = new Totals();
        var routes = stats.byRoute(orgId, null, period.from(), period.to()).entrySet().stream()
                .peek(entry -> total.add(entry.getValue()))
                .map(entry -> new AnalyticsDtos.RouteStats(entry.getKey(), entry.getValue().toStats()))
                .sorted(Comparator.comparing((AnalyticsDtos.RouteStats route) -> route.stats().requests()).reversed()
                        .thenComparing(AnalyticsDtos.RouteStats::routeId))
                .toList();
        return new AnalyticsDtos.Summary(period.from(), period.to(), total.toStats(), routes);
    }

    AnalyticsDtos.Route route(UUID orgId, UUID routeId, Instant from, Instant to) {
        var period = period(from, to);
        var totals = stats.byRoute(orgId, routeId, period.from(), period.to()).getOrDefault(routeId, new Totals());
        return new AnalyticsDtos.Route(period.from(), period.to(), routeId, totals.toStats());
    }

    AnalyticsDtos.Timeseries timeseries(UUID orgId, UUID routeId, Instant from, Instant to, String interval) {
        var period = period(from, to);
        Duration step = interval != null ? parse(interval) : defaultInterval(period);
        long seconds = step.toSeconds();
        // Widened to whole intervals, so that the first and last point cover as much as the others
        long first = Math.floorDiv(period.from().getEpochSecond(), seconds) * seconds;
        long end = Math.ceilDiv(period.to().getEpochSecond(), seconds) * seconds;
        if ((end - first) / seconds > MAX_POINTS) {
            throw ApiException.badRequest("That is more than " + MAX_POINTS
                    + " points; use a longer interval or a shorter period");
        }
        Instant alignedFrom = Instant.ofEpochSecond(first);
        Instant alignedTo = Instant.ofEpochSecond(end);
        var found = stats.byInterval(orgId, routeId, alignedFrom, alignedTo, step);
        var points = new ArrayList<AnalyticsDtos.Point>();
        for (long start = first; start < end; start += seconds) {
            points.add(new AnalyticsDtos.Point(Instant.ofEpochSecond(start),
                    found.getOrDefault(start, new Totals()).toStats()));
        }
        return new AnalyticsDtos.Timeseries(alignedFrom, alignedTo, step.toMinutes() + "m", points);
    }

    /** A number of minutes, hours or days, such as 5m, 1h or 1d. */
    private static Duration parse(String interval) {
        var matcher = INTERVAL.matcher(interval);
        if (matcher.matches()) {
            long amount = Long.parseLong(matcher.group(1));
            Duration step = switch (matcher.group(2)) {
                case "m" -> Duration.ofMinutes(amount);
                case "h" -> Duration.ofHours(amount);
                default -> Duration.ofDays(amount);
            };
            if (amount > 0 && step.compareTo(Duration.ofDays(1)) <= 0) {
                return step;
            }
        }
        throw ApiException.badRequest("interval must be from 1m to 1d, written like 5m, 1h or 1d");
    }

    private static Duration defaultInterval(Period period) {
        var length = Duration.between(period.from(), period.to());
        return DEFAULT_INTERVALS.stream()
                .filter(step -> length.dividedBy(step) <= DEFAULT_POINTS)
                .findFirst()
                .orElse(Duration.ofDays(1));
    }

    /** The last hour unless told otherwise. */
    private static Period period(Instant from, Instant to) {
        Instant now = Instant.now();
        Instant end = to != null ? to : now;
        // Checked before any arithmetic, which extreme values would overflow
        if (end.isBefore(Instant.EPOCH) || end.isAfter(now.plus(1, ChronoUnit.DAYS))
                || (from != null && (from.isBefore(Instant.EPOCH) || !from.isBefore(end)))) {
            throw ApiException.badRequest("from must be before to, and neither far outside the kept data");
        }
        Instant start = from != null ? from : end.minus(1, ChronoUnit.HOURS);
        if (Duration.between(start, end).compareTo(Retention.STATS) > 0) {
            throw ApiException.badRequest("The period can be at most " + Retention.STATS.toDays() + " days");
        }
        Instant minute = end.truncatedTo(ChronoUnit.MINUTES);
        return new Period(start.truncatedTo(ChronoUnit.MINUTES),
                minute.equals(end) ? end : minute.plus(1, ChronoUnit.MINUTES));
    }
}
