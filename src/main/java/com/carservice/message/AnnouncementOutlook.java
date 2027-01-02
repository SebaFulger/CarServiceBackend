package com.carservice.message;

import com.carservice.appointment.MessageBarrier;
import com.carservice.customer.ContactChannel;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * What its customer hears of an appointment. Without both there is nothing that they would have to know.
 *
 * @param barrier why somebody has to call, also next to a message that comes too late or perhaps for the second time
 */
record AnnouncementOutlook(
        @Nullable Message message, @Nullable MessageBarrier barrier) {

    static final AnnouncementOutlook NOTHING = new AnnouncementOutlook(null, null);

    enum News {
        CONFIRMED,
        MOVED,
        CANCELLED,
        /** The day before, or on the day itself. */
        REMINDER
    }

    /** @param at when it leaves at the earliest */
    record Message(News news, ContactChannel channel, Instant at) {}

    static AnnouncementOutlook barred(MessageBarrier barrier) {
        return new AnnouncementOutlook(null, barrier);
    }
}
