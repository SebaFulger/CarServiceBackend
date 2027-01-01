package com.carservice.admin;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** All that a platform admin may know about a shop. Names nobody but the shop itself. */
record AdminShopResponse(
        UUID id,
        String name,
        ShopState state,
        Instant createdAt,
        @Nullable Instant closedAt,
        @Nullable Instant lastSignInAt,
        long users,
        long customers,
        long vehicles,
        long serviceRecords,
        long storedBytes,
        long smsLast30Days,
        long messagesSentLast30Days,
        long messagesRefusedLast30Days,
        long customersStoppedLast30Days,
        @Nullable Instant messagesBlockedAt,
        int version) {}
