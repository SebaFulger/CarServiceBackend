package com.carservice.document;

import com.carservice.common.Language;
import com.carservice.common.openapi.Refuses;
import com.carservice.tenancy.SignedInUser;
import jakarta.annotation.security.RolesAllowed;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.OutputStream;
import java.time.LocalDate;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Files that are sent while they are read from the database. That happens in the thread of the request, which has the
 * session and with it the shop.
 */
@RestController
@RequestMapping(path = "/api/v1/exports", produces = "text/csv")
class ExportController {

    private final ExportService exports;

    ExportController(ExportService exports) {
        this.exports = exports;
    }

    @RolesAllowed("OWNER")
    @GetMapping("/customers.csv")
    @Refuses(429)
    void exportCustomers(
            @AuthenticationPrincipal SignedInUser me,
            @RequestParam(required = false) Language language,
            HttpServletResponse response)
            throws IOException {
        exports.customers(me, language, () -> csv(response, "customers.csv"));
    }

    @RolesAllowed("OWNER")
    @GetMapping("/vehicles.csv")
    @Refuses(429)
    void exportVehicles(
            @AuthenticationPrincipal SignedInUser me,
            @RequestParam(required = false) Language language,
            HttpServletResponse response)
            throws IOException {
        exports.vehicles(me, language, () -> csv(response, "vehicles.csv"));
    }

    @RolesAllowed("OWNER")
    @GetMapping("/service-records.csv")
    @Refuses(429)
    void exportServiceRecords(
            @AuthenticationPrincipal SignedInUser me,
            @RequestParam(required = false) Language language,
            @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to,
            HttpServletResponse response)
            throws IOException {
        exports.serviceRecords(me, language, from, to, () -> csv(response, "service-records.csv"));
    }

    /** nginx would collect the file in its memory while a slow client reads it. */
    private static OutputStream csv(HttpServletResponse response, String fileName) throws IOException {
        response.setContentType("text/csv;charset=UTF-8");
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, Downloads.disposition(fileName));
        response.setHeader("X-Accel-Buffering", "no");
        return response.getOutputStream();
    }
}
