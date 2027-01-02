package com.carservice.message;

import com.carservice.customer.ContactChannel;
import com.carservice.mail.CustomerEmail;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A message that is noted as possibly sent, and has to leave now. It is an email or an SMS, and the other one is null.
 *
 * @param announced null if it is not about an appointment
 */
record OutgoingMessage(
        UUID shopId,
        UUID id,
        @Nullable CustomerEmail email,
        @Nullable Sms sms,
        @Nullable Announced announced) {

    /** Only news of a cancellation leaves no time to count on. */
    boolean cancels() {
        return announced != null && announced.after() == null;
    }

    ContactChannel channel() {
        return sms == null ? ContactChannel.EMAIL : ContactChannel.SMS;
    }

    String recipient() {
        return sms == null ? email.recipient() : sms.number();
    }

    /** What is billed for it. An email costs nothing. */
    int parts() {
        return sms == null ? 0 : sms.parts();
    }

    /**
     * What the customer was believed to count on before the message and counts on with it, so that it can be taken back if
     * the message does not leave.
     */
    record Announced(
            UUID appointmentId,
            @Nullable Instant before,
            @Nullable Instant after) {}
}
