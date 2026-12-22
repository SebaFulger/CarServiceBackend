package com.carservice.auth;

import com.carservice.user.CurrentUserResponse;
import java.time.Duration;

/** What sign-in and refresh hand out. How the refresh token travels depends on the client. */
record IssuedSession(
        String accessToken,
        Duration accessTokenLifetime,
        String refreshToken,
        Duration refreshTokenLifetime,
        CurrentUserResponse user) {}
