package com.carservice.auth;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Arrays;
import java.util.Optional;
import org.springframework.http.HttpMethod;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/** Everything that works without an access token. An endpoint that is not listed here needs one. */
enum PublicEndpoint {
    REGISTER(HttpMethod.POST, "/api/v1/auth/register"),
    CSRF(HttpMethod.GET, "/api/v1/auth/csrf"),
    LOGIN(HttpMethod.POST, "/api/v1/auth/login"),
    REFRESH(HttpMethod.POST, "/api/v1/auth/refresh"),
    LOGOUT(HttpMethod.POST, "/api/v1/auth/logout"),
    MOBILE_LOGIN(HttpMethod.POST, "/api/v1/auth/mobile/login"),
    MOBILE_REFRESH(HttpMethod.POST, "/api/v1/auth/mobile/refresh"),
    MOBILE_LOGOUT(HttpMethod.POST, "/api/v1/auth/mobile/logout");

    private final RequestMatcher matcher;

    PublicEndpoint(HttpMethod method, String path) {
        this.matcher = PathPatternRequestMatcher.pathPattern(method, path);
    }

    static Optional<PublicEndpoint> of(HttpServletRequest request) {
        return Arrays.stream(values())
                .filter(endpoint -> endpoint.matcher.matches(request))
                .findFirst();
    }

    static boolean matches(HttpServletRequest request) {
        return of(request).isPresent();
    }

    /** These two act on a cookie the browser sends by itself, so another site could trigger them. */
    static boolean needsCsrfToken(HttpServletRequest request) {
        return REFRESH.matcher.matches(request) || LOGOUT.matcher.matches(request);
    }
}
