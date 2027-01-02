package com.carservice.auth;

import static org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher.pathPattern;

import com.carservice.common.error.ApiErrorWriter;
import com.carservice.common.security.RequestLimit;
import com.carservice.tenancy.SignedInUser;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.time.Duration;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/** What each kind of request may cost, see {@link RequestLimit}. */
class RateLimitFilter extends RequestLimit {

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

    RateLimitFilter(RateLimitProperties limits, ApiErrorWriter errors, Clock clock) {
        super(errors, clock);
        this.limits = limits;
    }

    @Override
    protected Allowance allowanceFor(HttpServletRequest request) {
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
                            OPEN_SHARE_LINK,
                            LOOK_UP_MESSAGE_LINK,
                            STOP_MESSAGES -> Kind.LINK;
                    case DOWNLOAD_SHARED_REPORT -> Kind.DOCUMENT;
                    case HEALTH, FEATURES, LEGAL_DOCUMENT, CSRF, LOGOUT, MOBILE_LOGOUT -> Kind.OTHER;
                })
                .orElseGet(() -> DOCUMENTS.matches(request) ? Kind.DOCUMENT : Kind.OTHER);
        Object userOrAddress =
                SignedInUser.current().<Object>map(SignedInUser::userId).orElseGet(request::getRemoteAddr);
        var caller = new Caller(kind, userOrAddress);
        return switch (kind) {
            case ACCOUNT_REQUEST -> new Allowance(caller, limits.accountRequestsPerHour(), Duration.ofHours(1));
            case SIGN_IN -> new Allowance(caller, limits.signInsPerMinute(), Duration.ofMinutes(1));
            case REFRESH -> new Allowance(caller, limits.refreshesPerMinute(), Duration.ofMinutes(1));
            case LINK -> new Allowance(caller, limits.linksPerMinute(), Duration.ofMinutes(1));
            case DOCUMENT -> new Allowance(caller, limits.documentsPerMinute(), Duration.ofMinutes(1));
            case OTHER -> new Allowance(caller, limits.otherPerMinute(), Duration.ofMinutes(1));
        };
    }
}
