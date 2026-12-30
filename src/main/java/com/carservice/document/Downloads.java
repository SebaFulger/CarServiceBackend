package com.carservice.document;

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

    static String disposition(String fileName) {
        return ContentDisposition.attachment().filename(fileName).build().toString();
    }
}
