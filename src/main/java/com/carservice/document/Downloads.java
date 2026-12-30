package com.carservice.document;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.OutputStream;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;

/**
 * Files that are made for one request. The header keeps a browser from opening them as part of the site, and without it
 * Spring would call a PDF {@code f.txt}. The web app chooses the name.
 */
final class Downloads {

    private Downloads() {}

    static ResponseEntity<byte[]> pdf(byte[] file) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition("report.pdf"))
                .body(file);
    }

    /** For what is read while it is sent. nginx would collect it in its memory while a slow client reads it. */
    static OutputStream unbuffered(HttpServletResponse response, String contentType) throws IOException {
        response.setContentType(contentType);
        response.setHeader("X-Accel-Buffering", "no");
        return response.getOutputStream();
    }

    static String disposition(String fileName) {
        return ContentDisposition.attachment().filename(fileName).build().toString();
    }
}
