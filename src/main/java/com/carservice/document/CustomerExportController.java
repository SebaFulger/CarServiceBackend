package com.carservice.document;

import com.carservice.common.openapi.Refuses;
import com.carservice.tenancy.SignedInUser;
import jakarta.annotation.security.RolesAllowed;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1/customers", produces = MediaType.APPLICATION_JSON_VALUE)
class CustomerExportController {

    private final ExportService exports;

    CustomerExportController(ExportService exports) {
        this.exports = exports;
    }

    @RolesAllowed("OWNER")
    @GetMapping("/{id}/export")
    @Refuses({404, 429})
    CustomerExportResponse exportCustomer(@AuthenticationPrincipal SignedInUser me, @PathVariable UUID id) {
        return exports.customer(me, id);
    }
}
