package com.carservice.auth;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Arrays;
import java.util.Optional;
import org.springframework.http.HttpMethod;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/** Everything that works without an access token. An endpoint that is not listed here needs one. */
enum PublicEndpoint {
    HEALTH(HttpMethod.GET, "/api/v1/health"),
    FEATURES(HttpMethod.GET, "/api/v1/features"),
    LEGAL_DOCUMENT(HttpMethod.GET, "/api/v1/legal/{document}"),
    REGISTER(HttpMethod.POST, "/api/v1/auth/register"),
    LOOK_UP_REGISTRATION(HttpMethod.POST, "/api/v1/auth/register/lookup"),
    CONFIRM_REGISTRATION(HttpMethod.POST, "/api/v1/auth/register/confirm"),
    REQUEST_PASSWORD_RESET(HttpMethod.POST, "/api/v1/auth/password-reset"),
    RESET_PASSWORD(HttpMethod.POST, "/api/v1/auth/password-reset/confirm"),
    LOOK_UP_EMAIL_CHANGE(HttpMethod.POST, "/api/v1/auth/email-change/lookup"),
    CONFIRM_EMAIL_CHANGE(HttpMethod.POST, "/api/v1/auth/email-change/confirm"),
    LOOK_UP_INVITATION(HttpMethod.POST, "/api/v1/auth/invitations/lookup"),
    ACCEPT_INVITATION(HttpMethod.POST, "/api/v1/auth/invitations/accept"),
    CSRF(HttpMethod.GET, "/api/v1/auth/csrf"),
    LOGIN(HttpMethod.POST, "/api/v1/auth/login"),
    REFRESH(HttpMethod.POST, "/api/v1/auth/refresh"),
    LOGOUT(HttpMethod.POST, "/api/v1/auth/logout"),
    MOBILE_LOGIN(HttpMethod.POST, "/api/v1/auth/mobile/login"),
    MOBILE_REFRESH(HttpMethod.POST, "/api/v1/auth/mobile/refresh"),
    MOBILE_LOGOUT(HttpMethod.POST, "/api/v1/auth/mobile/logout"),
    OPEN_SHARE_LINK(HttpMethod.POST, "/api/v1/share/report"),
    DOWNLOAD_SHARED_REPORT(HttpMethod.POST, "/api/v1/share/report.pdf"),
    LOOK_UP_MESSAGE_LINK(HttpMethod.POST, "/api/v1/messages/link/lookup"),
    STOP_MESSAGES(HttpMethod.POST, "/api/v1/messages/link/stop");

    private final RequestMatcher matcher;

    PublicEndpoint(HttpMethod method, String path) {
        RequestMatcher asked = PathPatternRequestMatcher.pathPattern(method, path);
        // Spring MVC answers HEAD wherever it answers GET.
        this.matcher = method == HttpMethod.GET
                ? new OrRequestMatcher(asked, PathPatternRequestMatcher.pathPattern(HttpMethod.HEAD, path))
                : asked;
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
