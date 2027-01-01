package com.carservice.auth;

import com.carservice.common.openapi.Refuses;
import com.carservice.tenancy.SignedInUser;
import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1/users/me/deletion", produces = MediaType.APPLICATION_JSON_VALUE)
class AccountDeletionController {

    private final AccountDeletionService deletions;

    AccountDeletionController(AccountDeletionService deletions) {
        this.deletions = deletions;
    }

    @RolesAllowed({"OWNER", "MECHANIC", "READ_ONLY"})
    @PostMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Refuses({409, 429})
    void deleteOwnAccount(
            @AuthenticationPrincipal SignedInUser me, @Valid @RequestBody DeleteOwnAccountRequest request) {
        deletions.deleteOwn(me, request);
    }
}
