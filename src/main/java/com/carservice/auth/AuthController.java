package com.carservice.auth;

import com.carservice.common.openapi.Refuses;
import com.carservice.common.web.LinkRequest;
import jakarta.annotation.security.PermitAll;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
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
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Refuses(403)
    void registerShop(@Valid @RequestBody RegisterRequest request) {
        registrations.request(request);
    }

    /** A POST only because of the token, which must not be in an address. */
    @PermitAll
    @PostMapping("/register/lookup")
    @Refuses({403, 404})
    RegistrationPreviewResponse lookUpRegistration(@Valid @RequestBody LinkRequest request) {
        return registrations.lookUp(request.token());
    }

    @PermitAll
    @PostMapping("/register/confirm")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Refuses({403, 404})
    void confirmRegistration(@Valid @RequestBody ConfirmRegistrationRequest request) {
        registrations.confirm(request);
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
    @Refuses({401, 403, 429})
    SessionResponse login(@Valid @RequestBody LoginRequest request, HttpServletResponse response) {
        return withCookie(signIns.signIn(request, SessionClient.WEB), response);
    }

    @PermitAll
    @PostMapping("/refresh")
    @Refuses({401, 403})
    SessionResponse refreshSession(
            @CookieValue(name = RefreshCookie.NAME, required = false) String refreshToken,
            HttpServletResponse response) {
        return withCookie(signIns.refresh(refreshToken, SessionClient.WEB), response);
    }

    @PermitAll
    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Refuses(403)
    void logout(
            @CookieValue(name = RefreshCookie.NAME, required = false) String refreshToken,
            @RequestParam(required = false) UUID sessionId,
            HttpServletResponse response) {
        // Otherwise someone else has signed in from another tab in the meantime, and the cookie is theirs.
        if (signIns.signOut(refreshToken, SessionClient.WEB, sessionId)) {
            response.addHeader(HttpHeaders.SET_COOKIE, cookie.cleared());
        }
    }

    private SessionResponse withCookie(IssuedSession session, HttpServletResponse response) {
        response.addHeader(
                HttpHeaders.SET_COOKIE, cookie.holding(session.refreshToken(), session.refreshTokenLifetime()));
        return SessionResponse.from(session);
    }
}
