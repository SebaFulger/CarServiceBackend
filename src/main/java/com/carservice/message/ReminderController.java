package com.carservice.message;

import com.carservice.common.paging.PageResponse;
import com.carservice.common.paging.Paging;
import com.carservice.tenancy.SignedInUser;
import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1/reminders", produces = MediaType.APPLICATION_JSON_VALUE)
class ReminderController {

    private final DueVehicles dueVehicles;

    ReminderController(DueVehicles dueVehicles) {
        this.dueVehicles = dueVehicles;
    }

    @RolesAllowed({"OWNER", "MECHANIC", "READ_ONLY"})
    @GetMapping
    PageResponse<DueVehicleResponse> listDueVehicles(
            @AuthenticationPrincipal SignedInUser me,
            @RequestParam(defaultValue = "0") @Min(0) @Max(Paging.LAST_PAGE) Integer page,
            @RequestParam(defaultValue = Paging.DEFAULT_SIZE) @Min(1) @Max(Paging.MAX_SIZE) Integer size) {
        return dueVehicles.list(me, PageRequest.of(page, size));
    }
}
