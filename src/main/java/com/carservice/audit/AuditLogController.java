package com.carservice.audit;

import com.carservice.common.paging.PageResponse;
import com.carservice.common.paging.Paging;
import com.carservice.common.paging.SortDirection;
import com.carservice.tenancy.SignedInUser;
import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1/audit-log", produces = MediaType.APPLICATION_JSON_VALUE)
class AuditLogController {

    private final AuditLogService log;

    AuditLogController(AuditLogService log) {
        this.log = log;
    }

    @RolesAllowed("OWNER")
    @GetMapping
    PageResponse<AuditEntryResponse> listAuditLog(
            @AuthenticationPrincipal SignedInUser me,
            @RequestParam(required = false) UUID subjectId,
            @RequestParam(required = false) UUID userId,
            @RequestParam(required = false) AuditAction action,
            @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to,
            @RequestParam(defaultValue = "0") @Min(0) @Max(Paging.LAST_PAGE) Integer page,
            @RequestParam(defaultValue = Paging.DEFAULT_SIZE) @Min(1) @Max(Paging.MAX_SIZE) Integer size) {
        var filter = new AuditFilter(subjectId, userId, action, from, to);
        return log.list(me.shopId(), filter, Paging.page(page, size, () -> "occurredAt", SortDirection.DESC));
    }
}
