package com.fluxgate.analyticsservice.usage;

import java.util.Arrays;
import java.util.stream.LongStream;

/**
 * Latency histogram whose bucket bounds grow by 25%, from 1 ms to 60 s, plus one bucket for anything
 * slower. Histograms add up, so percentiles of any period come from the summed counts. An estimate
 * lies in the same bucket as the true value.
 */
public final class LatencyBuckets {

    private static final long MAX_MS = 60_000;

    /** Inclusive upper bound of each bucket but the last. */
    private static final long[] BOUNDS = LongStream
            .iterate(1, ms -> ms < MAX_MS, ms -> Math.max(ms + 1, Math.round(ms * 1.25)))
            .boxed()
            .collect(java.util.stream.Collectors.collectingAndThen(java.util.stream.Collectors.toList(), list -> {
                list.add(MAX_MS);
                return list.stream().mapToLong(Long::longValue).toArray();
            }));

    public static final int COUNT = BOUNDS.length + 1;

    private LatencyBuckets() {
    }

    public static int index(long latencyMs) {
        int found = Arrays.binarySearch(BOUNDS, latencyMs);
        return found >= 0 ? found : -found - 1;
    }

    /**
     * Nearest rank, interpolated inside its bucket. 0 if there is nothing to measure, and 60000 for
     * anything slower than that.
     */
    public static long percentile(long[] counts, int percent) {
        long total = Arrays.stream(counts).sum();
        if (total == 0) {
            return 0;
        }
        long rank = (total * percent + 99) / 100;
        long before = 0;
        for (int i = 0; i < BOUNDS.length; i++) {
            if (before + counts[i] >= rank) {
                long lower = i == 0 ? 0 : BOUNDS[i - 1];
                return lower + Math.round((double) (BOUNDS[i] - lower) * (rank - before) / counts[i]);
            }
            before += counts[i];
        }
        return MAX_MS;
    }
}
