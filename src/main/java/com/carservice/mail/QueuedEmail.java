package com.carservice.mail;

import java.time.OffsetDateTime;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * An email that is due.
 *
 * @param shopId the shop that asked, or null for someone who is not signed in
 * @param reference the id of what it is about, or null if the recipient says it all
 * @param createdAt when it was asked for, which can be a day ago
 * @param lastAttempt whether it is given up if it cannot be sent now
 */
public record QueuedEmail(
        UUID id,
        EmailKind kind,
        String recipient,
        @Nullable UUID shopId,
        @Nullable UUID reference,
        OffsetDateTime createdAt,
        boolean lastAttempt) {}
