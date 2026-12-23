package com.fluxgate.analyticsservice.query;

import com.fluxgate.analyticsservice.usage.LatencyBuckets;

/** Counts and histogram of some set of minutes. Percentiles come only from the summed histogram. */
final class Totals {

    long requests;
    long clientErrors;
    long serverErrors;
    long rateLimited;
    final long[] buckets = new long[LatencyBuckets.COUNT];

    void add(Totals other) {
        requests += other.requests;
        clientErrors += other.clientErrors;
        serverErrors += other.serverErrors;
        rateLimited += other.rateLimited;
        for (int i = 0; i < buckets.length; i++) {
            buckets[i] += other.buckets[i];
        }
    }

    AnalyticsDtos.Stats toStats() {
        return new AnalyticsDtos.Stats(requests, clientErrors, serverErrors, rateLimited,
                requests == 0 ? 0 : (double) serverErrors / requests,
                LatencyBuckets.percentile(buckets, 50), LatencyBuckets.percentile(buckets, 95),
                LatencyBuckets.percentile(buckets, 99));
    }
}
