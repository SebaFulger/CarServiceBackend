package com.carservice.user;

import java.util.UUID;

/**
 * Published when someone is deactivated or removed, or deletes their account, while the shop is locked. Their sessions have to
 * end too, and what they had ahead of them needs somebody else.
 */
public record UserLostAccess(UUID userId) {}
