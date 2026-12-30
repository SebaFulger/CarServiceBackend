package com.carservice.common.web;

import com.carservice.common.error.ApiErrorWriter;
import com.carservice.common.error.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Refuses phone apps that are too old for this API, before anything else of the request is looked at (ADR 0020). Browsers
 * do not say who they are and always get in.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 3)
class ClientVersionFilter extends OncePerRequestFilter {

    static final String HEADER = "X-Client-Version";

    private static final Pattern CLIENT = Pattern.compile("(?:ios|android)/(.+)");

    /** Nobody may be kept signed in by an update. */
    private static final RequestMatcher SIGN_OUT =
            PathPatternRequestMatcher.pathPattern(HttpMethod.POST, "/api/v1/auth/mobile/logout");

    private final AppVersion minimum;
    private final ApiErrorWriter errors;

    ClientVersionFilter(ClientProperties clients, ApiErrorWriter errors) {
        this.minimum = clients.minimum();
        this.errors = errors;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return request.getHeader(HEADER) == null || SIGN_OUT.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (isNewEnough(request.getHeader(HEADER))) {
            chain.doFilter(request, response);
        } else {
            errors.write(request, response, ErrorCode.CLIENT_TOO_OLD);
        }
    }

    private boolean isNewEnough(String client) {
        Matcher parts = CLIENT.matcher(client);
        return parts.matches()
                && AppVersion.parse(parts.group(1))
                        .filter(version -> version.compareTo(minimum) >= 0)
                        .isPresent();
    }
}
