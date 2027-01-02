package com.carservice.user;

import java.util.UUID;

/** What sign-in needs to check a password before it knows the shop. */
public record Credentials(UUID userId, UUID shopId, String passwordHash) {}
