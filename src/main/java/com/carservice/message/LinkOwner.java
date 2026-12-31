package com.carservice.message;

import java.util.UUID;

/** Whom a message with a link went to. */
record LinkOwner(UUID shopId, UUID customerId) {}
