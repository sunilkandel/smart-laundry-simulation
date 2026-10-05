package laundry.config;

import java.util.concurrent.ThreadLocalRandom;

/** An inclusive range of simulated milliseconds, e.g. a washing time of 4000–6000 ms. */
public record DurationRange(long minMs, long maxMs) {

    public DurationRange {
        if (minMs < 0 || maxMs < minMs) {
            throw new IllegalArgumentException("Invalid duration range: " + minMs + "–" + maxMs + " ms");
        }
    }

    /** Picks a uniformly random duration. ThreadLocalRandom avoids contention between customer threads. */
    public long pick() {
        return ThreadLocalRandom.current().nextLong(minMs, maxMs + 1);
    }

    @Override
    public String toString() {
        return String.format("%.0f–%.0f s", minMs / 1000.0, maxMs / 1000.0);
    }
}
