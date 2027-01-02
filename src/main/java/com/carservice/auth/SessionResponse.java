package com.carservice.auth;

import com.carservice.user.CurrentUserResponse;
import java.util.UUID;

/** For the web, where the refresh token travels in a cookie. */
record SessionResponse(UUID sessionId, String accessToken, int expiresInSeconds, CurrentUserResponse user) {

    static SessionResponse from(IssuedSession session) {
        return new SessionResponse(
                session.sessionId(),
                session.accessToken(),
                (int) session.accessTokenLifetime().toSeconds(),
                session.user());
    }
}
