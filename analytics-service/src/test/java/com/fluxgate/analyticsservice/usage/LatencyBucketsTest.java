package com.fluxgate.analyticsservice.usage;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LatencyBucketsTest {

    @Test
    void anEstimateIsWithinAQuarterOfTheTrueValue() {
        for (long ms = 1; ms <= 60_000; ms++) {
            assertThat((double) estimate(ms)).isBetween(ms * 0.75 - 1, ms * 1.25 + 1);
        }
    }

    @Test
    void coversTheEdges() {
        assertThat(LatencyBuckets.percentile(new long[LatencyBuckets.COUNT], 99)).isZero();
        assertThat(estimate(0)).isLessThanOrEqualTo(1);
        assertThat(estimate(3_600_000)).isEqualTo(60_000);
    }

    private static long estimate(long ms) {
        var counts = new long[LatencyBuckets.COUNT];
        counts[LatencyBuckets.index(ms)] = 1;
        return LatencyBuckets.percentile(counts, 50);
    }
}
