package com.carservice.user;

import java.util.UUID;

/** Published when someone is deactivated or removed, while their row is locked. Their sessions have to end too. */
public record UserLostAccess(UUID userId) {}
