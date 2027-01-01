package com.carservice.user;

import java.util.UUID;

/**
 * Published while somebody who stays gets a role without appointments. What they had ahead of them needs somebody else, and
 * their sessions go on.
 */
public record UserCannotBeBooked(UUID userId) {}
