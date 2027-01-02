package com.carservice.support;

import java.util.UUID;

/** Someone who is signed in. */
public record Session(
        UUID shopId, UUID userId, String email, String password, String accessToken, String refreshToken) {}
