package com.carservice.auth;

import com.carservice.common.openapi.Refuses;
import com.carservice.erasure.CustomerErasureResponse;
import com.carservice.erasure.ErasurePreviews;
import com.carservice.tenancy.SignedInUser;
import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1/customers/{id}/erasure", produces = MediaType.APPLICATION_JSON_VALUE)
class CustomerErasureController {

    private final CustomerErasureService erasures;
    private final ErasurePreviews previews;

    CustomerErasureController(CustomerErasureService erasures, ErasurePreviews previews) {
        this.erasures = erasures;
        this.previews = previews;
    }

    @RolesAllowed("OWNER")
    @GetMapping
    @Refuses(404)
    CustomerErasureResponse getCustomerErasure(@AuthenticationPrincipal SignedInUser me, @PathVariable UUID id) {
        return previews.preview(me, id);
    }

    @RolesAllowed("OWNER")
    @PostMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Refuses({404, 429})
    void eraseCustomer(
            @AuthenticationPrincipal SignedInUser me,
            @PathVariable UUID id,
            @Valid @RequestBody EraseCustomerRequest request) {
        erasures.erase(me, id, request);
    }
}
