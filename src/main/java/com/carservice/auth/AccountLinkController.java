package com.carservice.auth;

import com.carservice.common.openapi.Refuses;
import com.carservice.common.web.LinkRequest;
import com.carservice.tenancy.SignedInUser;
import jakarta.annotation.security.PermitAll;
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

/** A forgotten password and a new address: first the question, then what the link in the email does. */
@RestController
@RequestMapping(path = "/api/v1", produces = MediaType.APPLICATION_JSON_VALUE)
class AccountLinkController {

    private final PasswordResetService passwordResets;
    private final EmailChangeService emailChanges;

    AccountLinkController(PasswordResetService passwordResets, EmailChangeService emailChanges) {
        this.passwordResets = passwordResets;
        this.emailChanges = emailChanges;
    }

    @PermitAll
    @PostMapping("/auth/password-reset")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void requestPasswordReset(@Valid @RequestBody PasswordResetRequest request) {
        passwordResets.request(request);
    }

    @PermitAll
    @PostMapping("/auth/password-reset/confirm")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Refuses(404)
    void resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
        passwordResets.reset(request);
    }

    @RolesAllowed({"OWNER", "MECHANIC", "READ_ONLY"})
    @PostMapping("/users/me/email-change")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Refuses(429)
    void requestEmailChange(@AuthenticationPrincipal SignedInUser me, @Valid @RequestBody ChangeEmailRequest request) {
        emailChanges.request(me, request);
    }

    @PermitAll
    @PostMapping("/auth/email-change/lookup")
    @Refuses(404)
    EmailChangePreviewResponse lookUpEmailChange(@Valid @RequestBody LinkRequest request) {
        return emailChanges.lookUp(request.token());
    }

    @PermitAll
    @PostMapping("/auth/email-change/confirm")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Refuses({404, 429})
    void confirmEmailChange(@Valid @RequestBody ConfirmEmailChangeRequest request) {
        emailChanges.confirm(request);
    }
}
