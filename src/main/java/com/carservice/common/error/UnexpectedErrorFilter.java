package com.carservice.common.error;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Handles what fails in the filters, for example when the database is down while the session is checked. Left alone,
 * the servlet container would log it after the request id is gone.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
class UnexpectedErrorFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(UnexpectedErrorFilter.class);

    private final ApiErrorWriter errors;

    UnexpectedErrorFilter(ApiErrorWriter errors) {
        this.errors = errors;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException {
        try {
            chain.doFilter(request, response);
        } catch (Exception e) {
            log.error("Unexpected error in a filter", e);
            if (!response.isCommitted()) {
                response.resetBuffer();
                errors.write(request, response, ErrorCode.INTERNAL_ERROR);
            }
        }
    }
}
