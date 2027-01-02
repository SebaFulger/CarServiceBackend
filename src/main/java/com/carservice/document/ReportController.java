package com.carservice.document;

import com.carservice.common.Language;
import com.carservice.common.openapi.Refuses;
import com.carservice.tenancy.SignedInUser;
import jakarta.annotation.security.RolesAllowed;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1", produces = MediaType.APPLICATION_PDF_VALUE)
class ReportController {

    private final ReportService reports;

    ReportController(ReportService reports) {
        this.reports = reports;
    }

    @RolesAllowed({"OWNER", "MECHANIC", "READ_ONLY"})
    @GetMapping("/vehicles/{id}/report.pdf")
    @Refuses({404, 429})
    ResponseEntity<byte[]> getVehicleReport(
            @AuthenticationPrincipal SignedInUser me,
            @PathVariable UUID id,
            @RequestParam(required = false) Language language) {
        return Downloads.pdf(reports.history(me, id, language));
    }

    @RolesAllowed({"OWNER", "MECHANIC", "READ_ONLY"})
    @GetMapping("/service-records/{id}/report.pdf")
    @Refuses({404, 429})
    ResponseEntity<byte[]> getServiceRecordReport(
            @AuthenticationPrincipal SignedInUser me,
            @PathVariable UUID id,
            @RequestParam(required = false) Language language) {
        return Downloads.pdf(reports.job(me, id, language));
    }
}
