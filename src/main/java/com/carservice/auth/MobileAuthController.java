package com.carservice.auth;

import com.carservice.common.openapi.Refuses;
import jakarta.annotation.security.PermitAll;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Sessions of the phone apps, which keep the refresh token themselves and send it in the body. */
@RestController
@RequestMapping(path = "/api/v1/auth/mobile", produces = MediaType.APPLICATION_JSON_VALUE)
class MobileAuthController {

    private final SignInService signIns;

    MobileAuthController(SignInService signIns) {
        this.signIns = signIns;
    }

    @PermitAll
    @PostMapping("/login")
    @Refuses({401, 403, 429})
    MobileSessionResponse mobileLogin(@Valid @RequestBody LoginRequest request) {
        return MobileSessionResponse.from(signIns.signIn(request, SessionClient.MOBILE));
    }

    @PermitAll
    @PostMapping("/refresh")
    @Refuses(401)
    MobileSessionResponse mobileRefresh(@Valid @RequestBody RefreshRequest request) {
        return MobileSessionResponse.from(signIns.refresh(request.refreshToken(), SessionClient.MOBILE));
    }

    @PermitAll
    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void mobileLogout(@Valid @RequestBody RefreshRequest request) {
        signIns.signOut(request.refreshToken(), SessionClient.MOBILE, null);
    }
}
