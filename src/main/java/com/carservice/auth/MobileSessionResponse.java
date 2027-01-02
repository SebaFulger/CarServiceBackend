package com.carservice.auth;

import com.carservice.user.CurrentUserResponse;

record MobileSessionResponse(String accessToken, int expiresInSeconds, String refreshToken, CurrentUserResponse user) {

    static MobileSessionResponse from(IssuedSession session) {
        return new MobileSessionResponse(
                session.accessToken(),
                (int) session.accessTokenLifetime().toSeconds(),
                session.refreshToken(),
                session.user());
    }
}
