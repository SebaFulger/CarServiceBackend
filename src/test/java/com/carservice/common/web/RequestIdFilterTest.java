package com.carservice.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.DispatcherType;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RequestIdFilterTest {

    private final RequestIdFilter filter = new RequestIdFilter();

    @Test
    void ignoresAnIdSentByTheClient() throws Exception {
        var request = new MockHttpServletRequest();
        request.addHeader("X-Request-Id", "chosen-by-client");
        var response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> {});

        assertThat(response.getHeader("X-Request-Id")).isNotBlank().isNotEqualTo("chosen-by-client");
    }

    @Test
    void putsTheIdOfTheResponseIntoTheLogAndRemovesItAfterwards() throws Exception {
        var response = new MockHttpServletResponse();
        var logged = new AtomicReference<String>();

        filter.doFilter(new MockHttpServletRequest(), response, (req, res) -> logged.set(MDC.get("requestId")));

        assertThat(logged.get()).isEqualTo(response.getHeader("X-Request-Id"));
        assertThat(MDC.get("requestId")).isNull();
    }

    @Test
    void keepsTheIdWhenTheContainerDispatchesTheErrorPage() throws Exception {
        var request = new MockHttpServletRequest();
        var first = new MockHttpServletResponse();
        filter.doFilter(request, first, (req, res) -> {});

        request.setDispatcherType(DispatcherType.ERROR);
        request.setAttribute("jakarta.servlet.error.request_uri", "/api/v1/vehicles");
        var second = new MockHttpServletResponse();
        filter.doFilter(request, second, (req, res) -> {});

        assertThat(second.getHeader("X-Request-Id")).isEqualTo(first.getHeader("X-Request-Id"));
    }
}
