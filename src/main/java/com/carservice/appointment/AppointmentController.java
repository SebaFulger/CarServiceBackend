package com.carservice.appointment;

import com.carservice.common.openapi.Refuses;
import com.carservice.requestkey.RequestKeys;
import com.carservice.tenancy.SignedInUser;
import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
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
@RequestMapping(path = "/api/v1/appointments", produces = MediaType.APPLICATION_JSON_VALUE)
class AppointmentController {

    private final AppointmentService appointments;

    AppointmentController(AppointmentService appointments) {
        this.appointments = appointments;
    }

    @RolesAllowed({"OWNER", "MECHANIC", "READ_ONLY"})
    @GetMapping
    CalendarResponse getCalendar(
            @AuthenticationPrincipal SignedInUser me,
            @RequestParam LocalDate from,
            @RequestParam LocalDate to,
            @RequestParam(required = false) UUID mechanicId,
            @RequestParam(required = false) UUID vehicleId) {
        return appointments.calendar(me, from, to, mechanicId, vehicleId);
    }

    @RolesAllowed({"OWNER", "MECHANIC"})
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Refuses({404, 409})
    AppointmentResponse createAppointment(
            @AuthenticationPrincipal SignedInUser me,
            @RequestHeader(name = RequestKeys.HEADER, required = false) UUID idempotencyKey,
            @Valid @RequestBody CreateAppointmentRequest request) {
        return appointments.create(me, idempotencyKey, request);
    }

    @RolesAllowed({"OWNER", "MECHANIC", "READ_ONLY"})
    @GetMapping("/{id}")
    @Refuses(404)
    AppointmentResponse getAppointment(@AuthenticationPrincipal SignedInUser me, @PathVariable UUID id) {
        return appointments.get(me, id);
    }

    @RolesAllowed({"OWNER", "MECHANIC"})
    @PutMapping("/{id}")
    @Refuses({404, 409})
    AppointmentResponse updateAppointment(
            @AuthenticationPrincipal SignedInUser me,
            @PathVariable UUID id,
            @Valid @RequestBody UpdateAppointmentRequest request) {
        return appointments.update(me, id, request);
    }
}
