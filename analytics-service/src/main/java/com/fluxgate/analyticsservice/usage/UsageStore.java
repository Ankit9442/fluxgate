package com.fluxgate.analyticsservice.usage;

import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

import com.fluxgate.common.events.UsageEvent;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Plain SQL: the upserts add histograms together, which entities cannot express. */
@Repository
public class UsageStore {

    private record Minute(UUID orgId, UUID routeId, Instant minute) {
    }

    private static final class Sums {
        long requests;
        long clientErrors;
        long serverErrors;
        long rateLimited;
        final long[] buckets = new long[LatencyBuckets.COUNT];

        void add(UsageEvent event) {
            int status = event.status();
            requests++;
            if (status == 429) {
                rateLimited++;
            }
            // 499 means the client went away, which is not an error
            if (status >= 400 && status < 499) {
                clientErrors++;
            }
            if (status >= 500) {
                serverErrors++;
            }
            // Neither says anything about how long a request takes
            if (status != 429 && status != 499) {
                buckets[LatencyBuckets.index(event.latencyMs())]++;
            }
        }
    }

    private final JdbcTemplate jdbc;

    UsageStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Counts the events that were not counted before. Marking and counting commit together. */
    @Transactional
    public void record(List<UsageEvent> events) {
        if (events.isEmpty()) {
            return;
        }
        Map<UUID, UsageEvent> unique = new LinkedHashMap<>();
        events.forEach(event -> unique.putIfAbsent(event.eventId(), event));
        // Sorted, like the rows below, so that concurrent consumers cannot deadlock
        var candidates = unique.values().stream().sorted(Comparator.comparing(UsageEvent::eventId)).toList();
        Timestamp now = Timestamp.from(Instant.now());
        int[][] inserted = jdbc.batchUpdate(
                "insert into processed_events (event_id, processed_at) values (?, ?) on conflict do nothing",
                candidates, candidates.size(), (statement, event) -> {
                    statement.setObject(1, event.eventId());
                    statement.setTimestamp(2, now);
                });

        Map<Minute, Sums> minutes = new TreeMap<>(Comparator.comparing(Minute::orgId)
                .thenComparing(Minute::routeId)
                .thenComparing(Minute::minute));
        for (int i = 0; i < candidates.size(); i++) {
            if (inserted[0][i] == 1) {
                var event = candidates.get(i);
                minutes.computeIfAbsent(new Minute(event.orgId(), event.routeId(),
                        event.occurredAt().truncatedTo(ChronoUnit.MINUTES)), key -> new Sums()).add(event);
            }
        }
        var rows = new ArrayList<>(minutes.entrySet());
        if (rows.isEmpty()) {
            return;
        }
        jdbc.batchUpdate("""
                insert into route_minute_stats as s (org_id, route_id, minute, requests, client_errors,
                    server_errors, rate_limited, latency_buckets)
                values (?, ?, ?, ?, ?, ?, ?, ?)
                on conflict (org_id, route_id, minute) do update set
                    requests = s.requests + excluded.requests,
                    client_errors = s.client_errors + excluded.client_errors,
                    server_errors = s.server_errors + excluded.server_errors,
                    rate_limited = s.rate_limited + excluded.rate_limited,
                    latency_buckets = array(select u.a + u.b
                        from unnest(s.latency_buckets, excluded.latency_buckets) with ordinality as u(a, b, i)
                        order by u.i)""",
                rows, rows.size(), (statement, row) -> {
                    var sums = row.getValue();
                    statement.setObject(1, row.getKey().orgId());
                    statement.setObject(2, row.getKey().routeId());
                    statement.setTimestamp(3, Timestamp.from(row.getKey().minute()));
                    statement.setLong(4, sums.requests);
                    statement.setLong(5, sums.clientErrors);
                    statement.setLong(6, sums.serverErrors);
                    statement.setLong(7, sums.rateLimited);
                    statement.setObject(8, Arrays.stream(sums.buckets).mapToObj(Long::toString)
                            .collect(Collectors.joining(",", "{", "}")), Types.OTHER);
                });
    }

    @Transactional
    public void purge(Instant eventsBefore, Instant statsBefore) {
        jdbc.update("delete from processed_events where processed_at < ?", Timestamp.from(eventsBefore));
        jdbc.update("delete from route_minute_stats where minute < ?", Timestamp.from(statsBefore));
    }
}
