package com.carservice.message;

import com.carservice.customer.ContactChannel;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** What the log knows of one message about something that is due, or of a call. The second constructor is for the query. */
record PastMessage(
        UUID id,
        Topic topic,
        String occasion,
        ContactChannel channel,
        MessageStatus status,
        @Nullable MessageReason reason,
        Instant dueAt) {

    PastMessage(
            UUID id,
            UUID customerId,
            UUID vehicleId,
            MessageKind kind,
            UUID subjectId,
            String occasion,
            ContactChannel channel,
            MessageStatus status,
            @Nullable MessageReason reason,
            Instant dueAt) {
        this(
                id,
                new Topic(customerId, vehicleId, kind, subjectId, Topic.sinceOf(occasion)),
                occasion,
                channel,
                status,
                reason,
                dueAt);
    }

    /** They were told, or will be. */
    boolean isHeard() {
        return status == MessageStatus.SENT || status == MessageStatus.WAITING;
    }

    /** Also if nobody can say. */
    boolean mayBeHeard() {
        return isHeard() || status == MessageStatus.UNKNOWN;
    }

    boolean isCall() {
        return channel == ContactChannel.PHONE;
    }

    /** Once it has left, the row has the time of that here. */
    ToldResponse told() {
        return new ToldResponse(channel, status, dueAt);
    }
}
