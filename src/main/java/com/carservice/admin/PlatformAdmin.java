package com.carservice.admin;

import java.util.UUID;

/**
 * The principal of a request to the platform area. Not a user of any shop, so nothing that works with a shop finds one
 * (ADR 0009).
 *
 * @param tokenHash names the session
 */
record PlatformAdmin(UUID id, String tokenHash) {}
