package com.carservice.admin;

import com.carservice.common.openapi.Refuses;
import jakarta.annotation.security.PermitAll;
import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1/admin/sessions", produces = MediaType.APPLICATION_JSON_VALUE)
class AdminSessionController {

    private final AdminSignInService signIns;
    private final AdminAccounts accounts;

    AdminSessionController(AdminSignInService signIns, AdminAccounts accounts) {
        this.signIns = signIns;
        this.accounts = accounts;
    }

    @PermitAll
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Refuses({401, 429})
    AdminSessionResponse signInAdmin(@Valid @RequestBody AdminSignInRequest request) {
        return signIns.signIn(request);
    }

    @RolesAllowed(AdminAccounts.ROLE)
    @DeleteMapping("/current")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void signOutAdmin(@AuthenticationPrincipal PlatformAdmin me) {
        accounts.endSession(me);
    }
}
