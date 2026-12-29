package com.carservice.auth;

import static org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher.pathPattern;

import com.carservice.common.error.ApiErrorWriter;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.tenancy.SignedInUser;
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
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Keeps one caller from flooding the API. The address is that of the connection, or the one nginx saw if
 * {@code server.forward-headers-strategy} says that nginx is there. The counters live in memory, so each instance of the
 * API counts on its own.
 */
class RateLimitFilter extends OncePerRequestFilter {

    /** A counter nobody touched for the longest period is full again, so it can be forgotten. */
    private static final Duration LONGEST_PERIOD = Duration.ofHours(1);

    private static final int MAX_COUNTERS = 100_000;

    private enum Kind {
        ACCOUNT_REQUEST,
        SIGN_IN,
        REFRESH,
        LINK,
        DOCUMENT,
        OTHER
    }

    /** Each of them reads a lot and takes a processor for a while. */
    private static final RequestMatcher DOCUMENTS = new OrRequestMatcher(
            pathPattern("/api/v1/vehicles/{id}/report.pdf"),
            pathPattern("/api/v1/service-records/{id}/report.pdf"),
            pathPattern("/api/v1/exports/*"),
            pathPattern("/api/v1/customers/{id}/export"));

    private record Caller(Kind kind, Object userOrAddress) {}

    private final RateLimitProperties limits;
    private final ApiErrorWriter errors;
    private final TimeMeter time;
    private final Cache<Caller, Bucket> counters = Caffeine.newBuilder()
            .expireAfterAccess(LONGEST_PERIOD)
            .maximumSize(MAX_COUNTERS)
            .build();

    RateLimitFilter(RateLimitProperties limits, ApiErrorWriter errors, Clock clock) {
        this.limits = limits;
        this.errors = errors;
        this.time = new ClockMeter(clock);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        ConsumptionProbe attempt =
                counters.get(callerOf(request), this::newCounter).tryConsumeAndReturnRemaining(1);
        if (attempt.isConsumed()) {
            chain.doFilter(request, response);
        } else {
            Duration wait = Duration.ofNanos(attempt.getNanosToWaitForRefill());
            errors.write(request, response, ApiException.tryAgainAfter(ErrorCode.RATE_LIMITED, wait));
        }
    }

    private static Caller callerOf(HttpServletRequest request) {
        Kind kind = PublicEndpoint.of(request)
                .map(endpoint -> switch (endpoint) {
                    case REGISTER, REQUEST_PASSWORD_RESET -> Kind.ACCOUNT_REQUEST;
                    case LOGIN, MOBILE_LOGIN -> Kind.SIGN_IN;
                    case REFRESH, MOBILE_REFRESH -> Kind.REFRESH;
                    case LOOK_UP_REGISTRATION,
                            CONFIRM_REGISTRATION,
                            RESET_PASSWORD,
                            LOOK_UP_EMAIL_CHANGE,
                            CONFIRM_EMAIL_CHANGE,
                            LOOK_UP_INVITATION,
                            ACCEPT_INVITATION,
                            OPEN_SHARE_LINK -> Kind.LINK;
                    case DOWNLOAD_SHARED_REPORT -> Kind.DOCUMENT;
                    case CSRF, LOGOUT, MOBILE_LOGOUT -> Kind.OTHER;
                })
                .orElseGet(() -> DOCUMENTS.matches(request) ? Kind.DOCUMENT : Kind.OTHER);
        Object userOrAddress =
                SignedInUser.current().<Object>map(SignedInUser::userId).orElseGet(request::getRemoteAddr);
        return new Caller(kind, userOrAddress);
    }

    private Bucket newCounter(Caller caller) {
        return switch (caller.kind()) {
            case ACCOUNT_REQUEST -> counter(limits.accountRequestsPerHour(), Duration.ofHours(1));
            case SIGN_IN -> counter(limits.signInsPerMinute(), Duration.ofMinutes(1));
            case REFRESH -> counter(limits.refreshesPerMinute(), Duration.ofMinutes(1));
            case LINK -> counter(limits.linksPerMinute(), Duration.ofMinutes(1));
            case DOCUMENT -> counter(limits.documentsPerMinute(), Duration.ofMinutes(1));
            case OTHER -> counter(limits.otherPerMinute(), Duration.ofMinutes(1));
        };
    }

    private Bucket counter(int requests, Duration period) {
        return Bucket.builder()
                .addLimit(limit -> limit.capacity(requests).refillGreedy(requests, period))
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
