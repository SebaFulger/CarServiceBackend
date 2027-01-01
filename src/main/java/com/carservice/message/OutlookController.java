package com.carservice.message;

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

/** What will be sent and what not. No client works that out for itself (ADR 0023). */
@RestController
@RequestMapping(path = "/api/v1", produces = MediaType.APPLICATION_JSON_VALUE)
class OutlookController {

    private final AppointmentOutlooks appointments;
    private final MessageOutlooks messages;
    private final MessageExamples examples;

    OutlookController(AppointmentOutlooks appointments, MessageOutlooks messages, MessageExamples examples) {
        this.appointments = appointments;
        this.messages = messages;
        this.examples = examples;
    }

    @RolesAllowed({"OWNER", "MECHANIC", "READ_ONLY"})
    @GetMapping("/appointments/{id}/outlook")
    @Refuses(404)
    AppointmentOutlookResponse getAppointmentOutlook(@AuthenticationPrincipal SignedInUser me, @PathVariable UUID id) {
        return appointments.of(me, id);
    }

    @RolesAllowed({"OWNER", "MECHANIC", "READ_ONLY"})
    @GetMapping("/vehicles/{id}/outlook")
    @Refuses(404)
    VehicleOutlookResponse getVehicleOutlook(@AuthenticationPrincipal SignedInUser me, @PathVariable UUID id) {
        return messages.ofVehicle(me, id);
    }

    @RolesAllowed({"OWNER", "MECHANIC", "READ_ONLY"})
    @GetMapping("/customers/{id}/reach")
    @Refuses(404)
    CustomerReachResponse getCustomerReach(@AuthenticationPrincipal SignedInUser me, @PathVariable UUID id) {
        return messages.ofCustomer(me, id);
    }

    @RolesAllowed("OWNER")
    @GetMapping("/shop/settings/messages")
    MessageExamplesResponse getMessageExamples(@AuthenticationPrincipal SignedInUser me) {
        return examples.of(me);
    }
}
