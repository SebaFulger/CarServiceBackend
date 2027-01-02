package com.carservice.message;

import com.carservice.common.openapi.Refuses;
import com.carservice.common.paging.PageResponse;
import com.carservice.common.paging.Paging;
import com.carservice.tenancy.SignedInUser;
import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1", produces = MediaType.APPLICATION_JSON_VALUE)
class ReminderController {

    private final DueVehicles dueVehicles;
    private final CustomerMessageService messages;

    ReminderController(DueVehicles dueVehicles, CustomerMessageService messages) {
        this.dueVehicles = dueVehicles;
        this.messages = messages;
    }

    @RolesAllowed({"OWNER", "MECHANIC", "READ_ONLY"})
    @GetMapping("/reminders")
    PageResponse<DueVehicleResponse> listDueVehicles(
            @AuthenticationPrincipal SignedInUser me,
            @RequestParam(required = false) Boolean told,
            @RequestParam(defaultValue = "0") @Min(0) @Max(Paging.LAST_PAGE) Integer page,
            @RequestParam(defaultValue = Paging.DEFAULT_SIZE) @Min(1) @Max(Paging.MAX_SIZE) Integer size) {
        return dueVehicles.list(me, told, PageRequest.of(page, size));
    }

    @RolesAllowed({"OWNER", "MECHANIC"})
    @PostMapping("/vehicles/{id}/told")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Refuses(404)
    void markCustomerTold(@AuthenticationPrincipal SignedInUser me, @PathVariable UUID id) {
        messages.noteCall(me, id);
    }
}
