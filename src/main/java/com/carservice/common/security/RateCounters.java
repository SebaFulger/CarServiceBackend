package com.carservice.common.security;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import io.github.bucket4j.TimeMeter;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Counts how often each caller does something, so that none of them does it too often. The counters live in memory, so each
 * instance of the API counts on its own.
 */
public final class RateCounters {

    private static final int MAX_COUNTERS = 100_000;

    private final TimeMeter time;
    private final Cache<Object, Bucket> counters;

    /** @param longestPeriod a counter that nobody has touched for so long is full again, so it can be forgotten */
    public RateCounters(Duration longestPeriod, Clock clock) {
        this.time = new ClockMeter(clock);
        this.counters = Caffeine.newBuilder()
                .expireAfterAccess(longestPeriod)
                .maximumSize(MAX_COUNTERS)
                .build();
    }

    /**
     * @param caller whose times count together. Has to be equal for each of them
     * @return how long to wait, or empty if it is not too often yet
     */
    public Optional<Duration> count(Object caller, int most, Duration period) {
        ConsumptionProbe attempt =
                counters.get(caller, any -> newCounter(most, period)).tryConsumeAndReturnRemaining(1);
        return attempt.isConsumed()
                ? Optional.empty()
                : Optional.of(Duration.ofNanos(attempt.getNanosToWaitForRefill()));
    }

    private Bucket newCounter(int most, Duration period) {
        return Bucket.builder()
                .addLimit(limit -> limit.capacity(most).refillGreedy(most, period))
                .withCustomTimePrecision(time)
                .build();
    }

    private record ClockMeter(Clock clock) implements TimeMeter {

        @Override
        public long currentTimeNanos() {
            Instant now = clock.instant();
            return TimeUnit.SECONDS.toNanos(now.getEpochSecond()) + now.getNano();
        }

        @Override
        public boolean isWallClockBased() {
            return true;
        }
    }
}
