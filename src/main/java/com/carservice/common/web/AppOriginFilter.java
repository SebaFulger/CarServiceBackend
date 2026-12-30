package com.carservice.common.web;

import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.util.List;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.stereotype.Component;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.filter.CorsFilter;

/**
 * Lets the phone apps, whose pages have an origin of their own, read the answers of the API (ADR 0015). It comes before
 * everything that can refuse a request: an app would see a refusal without these headers as "no connection". Spring
 * Security's own place for it is too late.
 *
 * <p>Never with credentials. Any program on a computer can serve a page at https://localhost, and no cookie may go there.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 2)
class AppOriginFilter extends CorsFilter {

    /** The defaults of Capacitor, on iOS and on Android. */
    private static final List<String> APPS = List.of("capacitor://localhost", "https://localhost");

    private static final RequestMatcher API = PathPatternRequestMatcher.pathPattern("/api/v1/**");
    private static final RequestMatcher ADMIN = PathPatternRequestMatcher.pathPattern("/api/v1/admin/**");

    AppOriginFilter() {
        super(request -> permission());
    }

    /**
     * Every other origin gets what it always got, without a header that would let a script read it. Spring would refuse
     * the request itself, and with it those of our own web app: behind nginx the API does not know its own address.
     */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String origin = request.getHeader(HttpHeaders.ORIGIN);
        return origin == null || !APPS.contains(origin) || !API.matches(request) || ADMIN.matches(request);
    }

    private static CorsConfiguration permission() {
        var permission = new CorsConfiguration();
        permission.setAllowedOrigins(APPS);
        permission.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE"));
        permission.setAllowedHeaders(List.of(
                HttpHeaders.AUTHORIZATION,
                HttpHeaders.CONTENT_TYPE,
                HttpHeaders.IF_NONE_MATCH,
                "Idempotency-Key",
                ClientVersionFilter.HEADER));
        permission.setExposedHeaders(
                List.of(HttpHeaders.DATE, HttpHeaders.ETAG, HttpHeaders.RETRY_AFTER, RequestIdFilter.HEADER));
        // As long as a web view remembers it at most. Until then each new address costs a question before the request.
        permission.setMaxAge(Duration.ofHours(2));
        return permission;
    }
}
