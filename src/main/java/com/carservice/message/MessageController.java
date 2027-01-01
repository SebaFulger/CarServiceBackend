package com.carservice.message;

import com.carservice.common.paging.PageResponse;
import com.carservice.common.paging.Paging;
import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1/messages", produces = MediaType.APPLICATION_JSON_VALUE)
class MessageController {

    private final CustomerMessageService messages;

    MessageController(CustomerMessageService messages) {
        this.messages = messages;
    }

    @RolesAllowed({"OWNER", "MECHANIC", "READ_ONLY"})
    @GetMapping
    PageResponse<CustomerMessageResponse> listMessages(
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) UUID appointmentId,
            @RequestParam(required = false) UUID vehicleId,
            @RequestParam(required = false) MessageStatus status,
            @RequestParam(defaultValue = "0") @Min(0) @Max(Paging.LAST_PAGE) Integer page,
            @RequestParam(defaultValue = Paging.DEFAULT_SIZE) @Min(1) @Max(Paging.MAX_SIZE) Integer size) {
        return messages.list(customerId, appointmentId, vehicleId, status, PageRequest.of(page, size));
    }
}
