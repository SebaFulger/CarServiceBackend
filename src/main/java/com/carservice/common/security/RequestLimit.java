package com.carservice.common.security;

import com.carservice.common.error.ApiErrorWriter;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Keeps one caller from flooding the API. The address is that of the connection, or the one nginx saw if
 * {@code server.forward-headers-strategy} says that nginx is there.
 */
public abstract class RequestLimit extends OncePerRequestFilter {

    private static final Duration LONGEST_PERIOD = Duration.ofHours(1);

    /** @param caller whose requests count together. Has to be equal for each of them */
    public record Allowance(Object caller, int requests, Duration period) {}

    private final ApiErrorWriter errors;
    private final RateCounters counters;

    protected RequestLimit(ApiErrorWriter errors, Clock clock) {
        this.errors = errors;
        this.counters = new RateCounters(LONGEST_PERIOD, clock);
    }

    protected abstract Allowance allowanceFor(HttpServletRequest request);

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Allowance allowance = allowanceFor(request);
        Optional<Duration> wait = counters.count(allowance.caller(), allowance.requests(), allowance.period());
        if (wait.isEmpty()) {
            chain.doFilter(request, response);
        } else {
            errors.write(request, response, ApiException.tryAgainAfter(ErrorCode.RATE_LIMITED, wait.get()));
        }
    }
}
