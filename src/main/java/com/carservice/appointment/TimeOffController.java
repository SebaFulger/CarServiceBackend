package com.carservice.appointment;

import com.carservice.common.openapi.Refuses;
import com.carservice.requestkey.RequestKeys;
import com.carservice.tenancy.SignedInUser;
import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1/time-off", produces = MediaType.APPLICATION_JSON_VALUE)
class TimeOffController {

    private final TimeOffService timeOff;

    TimeOffController(TimeOffService timeOff) {
        this.timeOff = timeOff;
    }

    @RolesAllowed("OWNER")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Refuses({404, 409})
    TimeOffResponse createTimeOff(
            @AuthenticationPrincipal SignedInUser me,
            @RequestHeader(name = RequestKeys.HEADER, required = false) UUID idempotencyKey,
            @Valid @RequestBody CreateTimeOffRequest request) {
        return timeOff.create(me, idempotencyKey, request);
    }

    @RolesAllowed("OWNER")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Refuses(404)
    void deleteTimeOff(@AuthenticationPrincipal SignedInUser me, @PathVariable UUID id) {
        timeOff.delete(me, id);
    }
}
