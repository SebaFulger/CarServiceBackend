package com.carservice.servicerecord;

import com.carservice.common.openapi.Refuses;
import com.carservice.common.paging.PageResponse;
import com.carservice.common.paging.Paging;
import com.carservice.common.paging.SortDirection;
import com.carservice.requestkey.RequestKeys;
import com.carservice.tenancy.SignedInUser;
import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1/service-records", produces = MediaType.APPLICATION_JSON_VALUE)
class ServiceRecordController {

    private final ServiceRecordService records;

    ServiceRecordController(ServiceRecordService records) {
        this.records = records;
    }

    @RolesAllowed({"OWNER", "MECHANIC", "READ_ONLY"})
    @GetMapping
    PageResponse<ServiceRecordItem> listServiceRecords(
            @RequestParam(required = false) @Size(max = 100) String q,
            @RequestParam(required = false) UUID vehicleId,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) UUID mechanicId,
            @RequestParam(required = false) ServiceRecordStatus status,
            @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to,
            @RequestParam(defaultValue = "0") @Min(0) @Max(Paging.LAST_PAGE) Integer page,
            @RequestParam(defaultValue = Paging.DEFAULT_SIZE) @Min(1) @Max(Paging.MAX_SIZE) Integer size,
            @RequestParam(defaultValue = "SERVICE_DATE") ServiceRecordSort sort,
            @RequestParam(defaultValue = "DESC") SortDirection direction) {
        var filter = new ServiceRecordFilter(q, vehicleId, customerId, mechanicId, status, from, to);
        return records.list(filter, Paging.page(page, size, sort, direction));
    }

    @RolesAllowed({"OWNER", "MECHANIC"})
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Refuses({404, 409})
    ServiceRecordResponse createServiceRecord(
            @AuthenticationPrincipal SignedInUser me,
            @RequestHeader(name = RequestKeys.HEADER, required = false) UUID idempotencyKey,
            @Valid @RequestBody CreateServiceRecordRequest request) {
        return records.create(me, idempotencyKey, request);
    }

    @RolesAllowed({"OWNER", "MECHANIC", "READ_ONLY"})
    @GetMapping("/{id}")
    @Refuses(404)
    ServiceRecordResponse getServiceRecord(@PathVariable UUID id) {
        return records.get(id);
    }

    @RolesAllowed({"OWNER", "MECHANIC"})
    @PutMapping("/{id}")
    @Refuses({404, 409})
    ServiceRecordResponse updateServiceRecord(
            @AuthenticationPrincipal SignedInUser me,
            @PathVariable UUID id,
            @RequestHeader(name = RequestKeys.HEADER, required = false) UUID idempotencyKey,
            @Valid @RequestBody UpdateServiceRecordRequest request) {
        return records.update(me, id, idempotencyKey, request);
    }

    @RolesAllowed("OWNER")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Refuses(404)
    void deleteServiceRecord(@AuthenticationPrincipal SignedInUser me, @PathVariable UUID id) {
        records.delete(me, id);
    }
}
