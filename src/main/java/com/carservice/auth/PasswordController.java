package com.carservice.auth;

import com.carservice.common.openapi.Refuses;
import com.carservice.tenancy.SignedInUser;
import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1/users/me/password", produces = MediaType.APPLICATION_JSON_VALUE)
class PasswordController {

    private final PasswordChangeService passwordChanges;

    PasswordController(PasswordChangeService passwordChanges) {
        this.passwordChanges = passwordChanges;
    }

    @RolesAllowed({"OWNER", "MECHANIC", "READ_ONLY"})
    @PutMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Refuses(429)
    void changePassword(@AuthenticationPrincipal SignedInUser me, @Valid @RequestBody ChangePasswordRequest request) {
        passwordChanges.change(me, request);
    }
}
