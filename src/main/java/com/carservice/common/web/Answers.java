package com.carservice.common.web;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.OutputStream;

/** For answers that a controller writes itself. */
public final class Answers {

    private Answers() {}

    /** For what is read while it is sent. nginx would collect it in its memory while a slow client reads it. */
    public static OutputStream unbuffered(HttpServletResponse response, String contentType) throws IOException {
        response.setContentType(contentType);
        response.setHeader("X-Accel-Buffering", "no");
        return response.getOutputStream();
    }
}
