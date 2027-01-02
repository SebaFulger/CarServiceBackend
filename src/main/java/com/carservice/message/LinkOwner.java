package com.carservice.message;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Whom a message with a link went to. */
record LinkOwner(UUID shopId, UUID customerId, @Nullable String recipient) {}
