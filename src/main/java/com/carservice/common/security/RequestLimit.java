package com.carservice.common.security;

import com.carservice.common.error.ApiErrorWriter;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import io.github.bucket4j.TimeMeter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Keeps one caller from flooding the API. The address is that of the connection, or the one nginx saw if
 * {@code server.forward-headers-strategy} says that nginx is there. The counters live in memory, so each instance of the
 * API counts on its own.
 */
public abstract class RequestLimit extends OncePerRequestFilter {

    /** A counter nobody touched for the longest period is full again, so it can be forgotten. */
    private static final Duration LONGEST_PERIOD = Duration.ofHours(1);

    private static final int MAX_COUNTERS = 100_000;

    /** @param caller whose requests count together. Has to be equal for each of them */
    public record Allowance(Object caller, int requests, Duration period) {}

    private final ApiErrorWriter errors;
    private final TimeMeter time;
    private final Cache<Object, Bucket> counters = Caffeine.newBuilder()
            .expireAfterAccess(LONGEST_PERIOD)
            .maximumSize(MAX_COUNTERS)
            .build();

    protected RequestLimit(ApiErrorWriter errors, Clock clock) {
        this.errors = errors;
        this.time = new ClockMeter(clock);
    }

    protected abstract Allowance allowanceFor(HttpServletRequest request);

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Allowance allowance = allowanceFor(request);
        ConsumptionProbe attempt = counters.get(allowance.caller(), caller -> newCounter(allowance))
                .tryConsumeAndReturnRemaining(1);
        if (attempt.isConsumed()) {
            chain.doFilter(request, response);
        } else {
            Duration wait = Duration.ofNanos(attempt.getNanosToWaitForRefill());
            errors.write(request, response, ApiException.tryAgainAfter(ErrorCode.RATE_LIMITED, wait));
        }
    }

    private Bucket newCounter(Allowance allowance) {
        return Bucket.builder()
                .addLimit(limit ->
                        limit.capacity(allowance.requests()).refillGreedy(allowance.requests(), allowance.period()))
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
