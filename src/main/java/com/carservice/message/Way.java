package com.carservice.message;

import com.carservice.customer.ContactChannel;
import org.jspecify.annotations.Nullable;

/**
 * Which way a message goes, or why it goes none.
 *
 * @param channel the one to take, or the one that does not work
 * @param obstacle null if the way is open
 */
record Way(ContactChannel channel, @Nullable MessageReason obstacle) {

    static Way open(ContactChannel channel) {
        return new Way(channel, null);
    }

    boolean isOpen() {
        return obstacle == null;
    }
}
