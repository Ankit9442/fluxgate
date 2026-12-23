package com.fluxgate.analyticsservice.query;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Every query is limited to one organization. The database does the adding up. */
@Repository
class StatsRepository {

    private final JdbcClient jdbc;

    StatsRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Totals per route; routeId null means all routes. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    Map<UUID, Totals> byRoute(UUID orgId, UUID routeId, Instant from, Instant to) {
        return grouped("route_id", orgId, routeId, from, to, null, UUID.class);
    }

    /** Totals per interval, keyed by its start in epoch seconds. Intervals without data are absent. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    Map<Long, Totals> byInterval(UUID orgId, UUID routeId, Instant from, Instant to, Duration interval) {
        return grouped("floor(extract(epoch from minute) / :step)::bigint * :step", orgId, routeId, from, to,
                interval, Long.class);
    }

    /** The grouping expression is one of the two constants above, never input. */
    private <K> Map<K, Totals> grouped(String group, UUID orgId, UUID routeId, Instant from, Instant to,
            Duration interval, Class<K> type) {
        String where = " where org_id = :org and minute >= :from and minute < :to"
                + (routeId == null ? "" : " and route_id = :route");
        Map<String, Object> params = new HashMap<>();
        params.put("org", orgId);
        params.put("from", from.atOffset(ZoneOffset.UTC));
        params.put("to", to.atOffset(ZoneOffset.UTC));
        if (routeId != null) {
            params.put("route", routeId);
        }
        if (interval != null) {
            params.put("step", interval.toSeconds());
        }

        Map<K, Totals> totals = new HashMap<>();
        jdbc.sql("select " + group + " as k, sum(requests), sum(client_errors), sum(server_errors), "
                + "sum(rate_limited) from route_minute_stats" + where + " group by 1")
                .params(params)
                .query(row -> {
                    var entry = new Totals();
                    entry.requests = row.getLong(2);
                    entry.clientErrors = row.getLong(3);
                    entry.serverErrors = row.getLong(4);
                    entry.rateLimited = row.getLong(5);
                    totals.put(row.getObject(1, type), entry);
                });
        jdbc.sql("select " + group + " as k, u.i, sum(u.n) from route_minute_stats "
                + "cross join lateral unnest(latency_buckets) with ordinality as u(n, i)" + where
                + " group by 1, 2")
                .params(params)
                .query(row -> {
                    totals.get(row.getObject(1, type)).buckets[row.getInt(2) - 1] = row.getLong(3);
                });
        return totals;
    }
}
