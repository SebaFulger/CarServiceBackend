package com.carservice.auth;

import com.carservice.user.CurrentUserResponse;

/** For the web, where the refresh token travels in a cookie. */
record SessionResponse(String accessToken, int expiresInSeconds, CurrentUserResponse user) {

    static SessionResponse from(IssuedSession session) {
        return new SessionResponse(
                session.accessToken(), (int) session.accessTokenLifetime().toSeconds(), session.user());
    }
}
