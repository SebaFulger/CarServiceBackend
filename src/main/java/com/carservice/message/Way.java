package com.carservice.message;

import com.carservice.appointment.MessageBarrier;
import com.carservice.customer.ContactChannel;
import org.jspecify.annotations.Nullable;

/**
 * Which way a message goes, or why it goes none.
 *
 * @param channel the one to take, or the one that does not work
 * @param barrier null if the way is open
 */
record Way(ContactChannel channel, @Nullable MessageBarrier barrier) {

    static Way open(ContactChannel channel) {
        return new Way(channel, null);
    }

    boolean isOpen() {
        return barrier == null;
    }
}
