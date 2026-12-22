package com.carservice.common.web;

import com.carservice.common.error.ApiErrorWriter;
import com.carservice.common.error.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Refuses large bodies before anything reads them, also those sent in chunks without saying how long they are. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 2)
class BodyLimitFilter extends OncePerRequestFilter {

    private final int maxBytes;
    private final ApiErrorWriter errors;

    BodyLimitFilter(RequestProperties properties, ApiErrorWriter errors) {
        this.maxBytes = Math.toIntExact(properties.maxBodySize().toBytes());
        this.errors = errors;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long announced = request.getContentLengthLong();
        if (announced > maxBytes) {
            errors.write(request, response, ErrorCode.PAYLOAD_TOO_LARGE);
        } else if (announced >= 0) {
            chain.doFilter(request, response);
        } else {
            byte[] body = request.getInputStream().readNBytes(maxBytes + 1);
            if (body.length > maxBytes) {
                errors.write(request, response, ErrorCode.PAYLOAD_TOO_LARGE);
            } else {
                chain.doFilter(new RequestWithReadBody(request, body), response);
            }
        }
    }

    private static final class RequestWithReadBody extends HttpServletRequestWrapper {

        private final ServletInputStream body;

        RequestWithReadBody(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = new ReadBody(body);
        }

        @Override
        public ServletInputStream getInputStream() {
            return body;
        }
    }

    private static final class ReadBody extends ServletInputStream {

        private final ByteArrayInputStream content;

        ReadBody(byte[] content) {
            this.content = new ByteArrayInputStream(content);
        }

        @Override
        public int read() {
            return content.read();
        }

        @Override
        public int read(byte[] buffer, int offset, int length) {
            return content.read(buffer, offset, length);
        }

        @Override
        public boolean isFinished() {
            return content.available() == 0;
        }

        @Override
        public boolean isReady() {
            return true;
        }

        @Override
        public void setReadListener(ReadListener listener) {
            throw new UnsupportedOperationException("The API reads bodies synchronously");
        }
    }
}
