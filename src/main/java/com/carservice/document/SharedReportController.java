package com.carservice.document;

import com.carservice.common.Language;
import com.carservice.common.openapi.AnswersWith;
import com.carservice.common.openapi.Refuses;
import jakarta.annotation.security.PermitAll;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.io.IOException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** For whoever has a share link, without an account. */
@RestController
@RequestMapping(path = "/api/v1/share", produces = MediaType.APPLICATION_JSON_VALUE)
class SharedReportController {

    private final SharedReportService reports;

    SharedReportController(SharedReportService reports) {
        this.reports = reports;
    }

    @PermitAll
    @PostMapping("/report")
    @AnswersWith(SharedReport.class)
    @Refuses(404)
    void openShareLink(@Valid @RequestBody OpenShareLinkRequest request, HttpServletResponse response)
            throws IOException {
        reports.open(request.token(), () -> {
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            return response.getOutputStream();
        });
    }

    @PermitAll
    @PostMapping(path = "/report.pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    @Refuses({404, 429})
    ResponseEntity<byte[]> downloadSharedReport(
            @Valid @RequestBody OpenShareLinkRequest request, @RequestParam(required = false) Language language) {
        return Downloads.pdf(reports.download(request.token(), language));
    }
}
