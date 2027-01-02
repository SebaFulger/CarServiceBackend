package com.carservice.appointment;

/** Why no message reaches a customer, the first that applies. Complete, because clients have a word for each. */
public enum MessageBarrier {
    BLOCKED_BY_PLATFORM,
    /** The phone of the shop costs whoever calls it extra. */
    PREMIUM_NUMBER,
    /** For all shops and for a time. What waited before leaves afterwards. */
    PAUSED,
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
    NO_ANSWER
}
