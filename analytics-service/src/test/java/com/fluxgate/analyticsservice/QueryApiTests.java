package com.fluxgate.analyticsservice;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import com.fluxgate.analyticsservice.usage.UsageStore;
import com.fluxgate.common.events.UsageEvent;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;

class QueryApiTests extends AbstractAnalyticsTest {

    /** The start of an hour, two to three hours ago. */
    private static final Instant BASE = Instant.now().truncatedTo(ChronoUnit.HOURS).minus(2, ChronoUnit.HOURS);
    private static final String PERIOD = "from=" + BASE + "&to=" + BASE.plus(10, ChronoUnit.MINUTES);

    @Autowired
    UsageStore store;

    private final UUID org = UUID.randomUUID();
    private final UUID route = UUID.randomUUID();
    private final String token = token(org, UUID.randomUUID());

    private void record(int count, UUID routeId, int status, long latencyMs, int minute) {
        var events = new ArrayList<UsageEvent>(Collections.nCopies(count, null));
        events.replaceAll(ignored -> event(org, routeId, status, latencyMs, BASE.plus(minute, ChronoUnit.MINUTES)));
        store.record(events);
    }

    @Test
    void percentilesComeFromTheMergedHistogramsNotFromAveragingMinutes() throws Exception {
        record(90, route, 200, 100, 0);
        record(10, route, 500, 1000, 1);

        String body = ok("/api/analytics/summary?" + PERIOD, token);

        assertThat(number(body, "$.totals.requests")).isEqualTo(100);
        assertThat(number(body, "$.totals.serverErrors")).isEqualTo(10);
        assertThat(JsonPath.<Double>read(body, "$.totals.errorRate")).isEqualTo(0.1);
        assertThat(number(body, "$.totals.p50Ms")).isBetween(75L, 125L);
        // Averaging the two minutes' p95 would give about 550
        assertThat(number(body, "$.totals.p95Ms")).isBetween(750L, 1250L);
        assertThat(number(body, "$.routes[0].stats.requests")).isEqualTo(100);
    }

    @Test
    void rateLimitedAndAbandonedRequestsAreCountedButNotTimed() throws Exception {
        record(1, route, 200, 100, 0);
        record(5, route, 429, 1, 0);
        record(5, route, 499, 30_000, 0);
        record(2, route, 404, 100, 0);

        String body = ok("/api/analytics/routes/" + route + "?" + PERIOD, token);

        assertThat(number(body, "$.stats.requests")).isEqualTo(13);
        assertThat(number(body, "$.stats.rateLimited")).isEqualTo(5);
        assertThat(number(body, "$.stats.clientErrors")).isEqualTo(7);
        assertThat(number(body, "$.stats.serverErrors")).isZero();
        assertThat(number(body, "$.stats.p99Ms")).isBetween(75L, 125L);
        assertThat(number(body, "$.stats.p50Ms")).isBetween(75L, 125L);
    }

    @Test
    void theTimeseriesMergesIntoIntervalsAndFillsGapsWithZeros() throws Exception {
        record(2, route, 200, 10, 1);
        record(3, route, 200, 10, 4);
        record(1, route, 500, 10, 11);
        record(7, UUID.randomUUID(), 200, 10, 1);

        String body = ok("/api/analytics/timeseries?interval=5m&routeId=" + route + "&from="
                + BASE.plus(2, ChronoUnit.MINUTES) + "&to=" + BASE.plus(18, ChronoUnit.MINUTES), token);

        // Widened to whole intervals: minute 0 to minute 20
        assertThat(JsonPath.<String>read(body, "$.from")).isEqualTo(BASE.toString());
        assertThat(JsonPath.<List<Integer>>read(body, "$.points[*].stats.requests")).containsExactly(5, 0, 1, 0);
        assertThat(JsonPath.<String>read(body, "$.points[1].start"))
                .isEqualTo(BASE.plus(5, ChronoUnit.MINUTES).toString());
        assertThat(number(body, "$.points[1].stats.p99Ms")).isZero();
        assertThat(JsonPath.<Double>read(body, "$.points[2].stats.errorRate")).isEqualTo(1.0);
    }

    @Test
    void theNumberOfPointsIsCapped() throws Exception {
        String thousandMinutes = "from=" + BASE.minus(1000, ChronoUnit.MINUTES) + "&to=" + BASE;

        assertThat(JsonPath.<List<?>>read(ok("/api/analytics/timeseries?interval=1m&" + thousandMinutes, token),
                "$.points")).hasSize(1000);
        assertThat(get("/api/analytics/timeseries?interval=1m&from=" + BASE.minus(1001, ChronoUnit.MINUTES)
                + "&to=" + BASE, token).statusCode()).isEqualTo(400);
        // Without an interval one is chosen to fit
        assertThat(JsonPath.<String>read(ok("/api/analytics/timeseries?" + thousandMinutes, token), "$.interval"))
                .isEqualTo("5m");
    }

    @Test
    void refusesUnusableParameters() throws Exception {
        for (String query : List.of("interval=30s", "interval=90s", "interval=2d", "interval=0m", "interval=x",
                "from=yesterday", "from=" + BASE + "&to=" + BASE, "from=" + BASE.minus(31, ChronoUnit.DAYS),
                "from=-1000000000-01-01T00:00:00Z", "to=+1000000000-01-01T00:00:00Z")) {
            var response = get("/api/analytics/timeseries?" + query, token);
            assertThat(response.statusCode()).as(query).isEqualTo(400);
            assertThat(response.headers().firstValue("Content-Type").orElseThrow())
                    .startsWith("application/problem+json");
        }
    }

    @Test
    void anOrganizationSeesOnlyItsOwnNumbers() throws Exception {
        record(4, route, 200, 10, 0);
        String stranger = token(UUID.randomUUID(), UUID.randomUUID());

        String summary = ok("/api/analytics/summary?orgId=" + org + "&" + PERIOD, stranger);
        String theirRoute = ok("/api/analytics/routes/" + route + "?" + PERIOD, stranger);
        String series = ok("/api/analytics/timeseries?interval=10m&routeId=" + route + "&" + PERIOD, stranger);

        assertThat(number(summary, "$.totals.requests")).isZero();
        assertThat(JsonPath.<List<?>>read(summary, "$.routes")).isEmpty();
        assertThat(number(theirRoute, "$.stats.requests")).isZero();
        assertThat(JsonPath.<List<Integer>>read(series, "$.points[*].stats.requests")).containsExactly(0);
    }

    @Test
    void onlyAValidTokenGetsIn() throws Exception {
        UUID user = UUID.randomUUID();
        var expired = token(signingKey, org, user,
                claims -> claims.expirationTime(java.util.Date.from(Instant.now().minusSeconds(300))));
        var wrongIssuer = token(signingKey, org, user, claims -> claims.issuer("someone-else"));
        var wrongAudience = token(signingKey, org, user, claims -> claims.audience("another"));
        var noOrg = token(signingKey, org, user, claims -> claims.claim("org", null));
        var forged = token(key(), org, user, claims -> { });

        for (String bad : new String[] { null, "nonsense", expired, wrongIssuer, wrongAudience, noOrg, forged }) {
            assertThat(get("/api/analytics/summary", bad).statusCode()).as(bad).isEqualTo(401);
        }
    }

    @Test
    void aRemovedMemberIsRefusedAtOnce() throws Exception {
        UUID user = UUID.randomUUID();
        String memberToken = token(org, user);
        ok("/api/analytics/summary", memberToken);

        removedUsers.add(user.toString());

        assertThat(get("/api/analytics/summary", memberToken).statusCode()).isEqualTo(401);
    }

    @Test
    void accessIsRefusedWhenTheMemberCannotBeChecked() throws Exception {
        userStatusDown = true;
        try {
            var response = get("/api/analytics/summary", token);

            assertThat(response.statusCode()).isEqualTo(503);
            assertThat(response.headers().firstValue("Content-Type").orElseThrow())
                    .startsWith("application/problem+json");
        }
        finally {
            userStatusDown = false;
        }
    }

    private String ok(String path, String bearer) throws Exception {
        var response = get(path, bearer);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return response.body();
    }

    private static long number(String body, String path) {
        return JsonPath.<Number>read(body, path).longValue();
    }
}
