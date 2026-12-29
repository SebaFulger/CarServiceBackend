package com.carservice.common.error;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.apache.coyote.BadRequestException;
import org.apache.coyote.CloseNowException;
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
        } catch (BadRequestException e) {
            // From Tomcat while a filter read the body: the client sent broken chunks or closed the connection.
            answer(request, response, ErrorCode.MALFORMED_REQUEST);
        } catch (Exception e) {
            if (response.isCommitted()) {
                cutOff(e);
            }
            log.error("Unexpected error in a filter", e);
            answer(request, response, ErrorCode.INTERNAL_ERROR);
        }
    }

    /** Ended in the usual way, half of a file would look like all of it. */
    private static void cutOff(Exception e) throws CloseNowException {
        // By then only a client that is gone, or that reads for too long, causes one of these.
        if (!(e instanceof IOException)) {
            log.error("Unexpected error in the middle of an answer", e);
        }
        throw new CloseNowException(e);
    }

    private void answer(HttpServletRequest request, HttpServletResponse response, ErrorCode code) throws IOException {
        if (!response.isCommitted()) {
            response.resetBuffer();
            errors.write(request, response, code);
        }
    }
}
