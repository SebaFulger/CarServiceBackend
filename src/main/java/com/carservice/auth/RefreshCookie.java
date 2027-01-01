package com.carservice.auth;

import java.time.Duration;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/** Keeps the web client's refresh token where scripts cannot read it and other sites cannot make use of it. */
@Component
class RefreshCookie {

    static final String NAME = "refresh_token";

    private final boolean secure;

    RefreshCookie(SessionProperties settings) {
        this.secure = settings.secureCookies();
    }

    String holding(String refreshToken, Duration lifetime) {
        return ResponseCookie.from(NAME, refreshToken)
                .httpOnly(true)
                .secure(secure)
                .sameSite("Strict")
                .path("/api/v1/auth")
                .maxAge(lifetime)
                .build()
                .toString();
    }

    String cleared() {
        return holding("", Duration.ZERO);
    }
}
