package com.carservice.message;

import com.carservice.mail.CustomerEmail;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A message that is noted as possibly sent, and has to leave now.
 *
 * @param announced null if it is not about an appointment
 */
record OutgoingMessage(
        UUID shopId, UUID id, CustomerEmail email, @Nullable Announced announced) {

    /**
     * What the customer was believed to count on before the message and counts on with it, so that it can be taken back if
     * the message does not leave.
     */
    record Announced(
            UUID appointmentId,
            @Nullable Instant before,
            @Nullable Instant after) {}
}
