package com.carservice.auth;

import jakarta.annotation.security.PermitAll;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Registration, and sessions on the web. */
@RestController
@RequestMapping(path = "/api/v1/auth", produces = MediaType.APPLICATION_JSON_VALUE)
class AuthController {

    private final RegistrationService registrations;
    private final SignInService signIns;
    private final RefreshCookie cookie;

    AuthController(RegistrationService registrations, SignInService signIns, RefreshCookie cookie) {
        this.registrations = registrations;
        this.signIns = signIns;
        this.cookie = cookie;
    }

    @PermitAll
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    RegistrationResponse registerShop(@Valid @RequestBody RegisterRequest request) {
        return registrations.register(request);
    }

    @PermitAll
    @GetMapping("/csrf")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void issueCsrfToken(CsrfToken token) {
        // Spring Security sets the cookie the first time the token is read.
        token.getToken();
    }

    @PermitAll
    @PostMapping("/login")
    ResponseEntity<SessionResponse> login(@Valid @RequestBody LoginRequest request) {
        return withCookie(signIns.signIn(request, SessionClient.WEB));
    }

    @PermitAll
    @PostMapping("/refresh")
    ResponseEntity<SessionResponse> refreshSession(
            @CookieValue(name = RefreshCookie.NAME, required = false) String refreshToken) {
        return withCookie(signIns.refresh(refreshToken, SessionClient.WEB));
    }

    @PermitAll
    @PostMapping("/logout")
    ResponseEntity<Void> logout(@CookieValue(name = RefreshCookie.NAME, required = false) String refreshToken) {
        signIns.signOut(refreshToken, SessionClient.WEB);
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, cookie.cleared())
                .build();
    }

    private ResponseEntity<SessionResponse> withCookie(IssuedSession session) {
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie.holding(session.refreshToken(), session.refreshTokenLifetime()))
                .body(SessionResponse.from(session));
    }
}
