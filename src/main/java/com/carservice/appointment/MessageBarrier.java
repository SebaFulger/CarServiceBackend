package com.carservice.appointment;

import com.carservice.shop.Shop;
import org.jspecify.annotations.Nullable;

/** Why no message reaches a customer, the first that applies. Complete, because clients have a word for each. */
public enum MessageBarrier {
    BLOCKED_BY_PLATFORM,
    /** The phone of the shop costs whoever calls it extra. */
    PREMIUM_NUMBER,
    NO_CUSTOMER,
    ARCHIVED,
    SWITCHED_OFF,
    STOPPED,
    NO_CONSENT,
    ADDRESS_REFUSED,
    NO_MOBILE_NUMBER,
    SMS_OFF,
    NO_ADDRESS,
    LIMIT,
    TOO_LATE,
    NOT_TOLD,
    NO_ANSWER;

    /** Why the shop sends nothing at all, or null. */
    public static @Nullable MessageBarrier of(Shop shop) {
        if (shop.areMessagesBlocked()) {
            return BLOCKED_BY_PLATFORM;
        }
        return shop.hasPremiumNumber() ? PREMIUM_NUMBER : null;
    }
}
