package com.carservice.auth;

import com.carservice.user.CurrentUserResponse;
import java.time.Duration;
import java.util.UUID;

/** What sign-in and refresh hand out. How the refresh token travels depends on the client. */
record IssuedSession(
        UUID sessionId,
        String accessToken,
        Duration accessTokenLifetime,
        String refreshToken,
        Duration refreshTokenLifetime,
        CurrentUserResponse user) {}
