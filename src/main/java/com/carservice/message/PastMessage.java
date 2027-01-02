package com.carservice.message;

import com.carservice.customer.ContactChannel;
import java.time.Instant;
import java.util.UUID;

/** What the log knows of one message about something that is due, or of a call. The second constructor is for the query. */
record PastMessage(UUID id, Topic topic, String occasion, ContactChannel channel, MessageStatus status, Instant dueAt) {

    PastMessage(
            UUID id,
            UUID customerId,
            UUID vehicleId,
            MessageKind kind,
            UUID subjectId,
            String occasion,
            ContactChannel channel,
            MessageStatus status,
            Instant dueAt) {
        this(
                id,
                new Topic(customerId, vehicleId, kind, subjectId, Topic.sinceOf(occasion)),
                occasion,
                channel,
                status,
                dueAt);
    }

    boolean isWaiting() {
        return status == MessageStatus.WAITING;
    }

    /** @param waitingLeaves whether one that waits does, as things are now */
    boolean isHeard(boolean waitingLeaves) {
        return status == MessageStatus.SENT || isWaiting() && waitingLeaves;
    }

    boolean isCall() {
        return channel == ContactChannel.PHONE;
    }

    /** Once it has left, the row has the time of that here. */
    ToldResponse told() {
        return new ToldResponse(channel, status, dueAt);
    }
}
