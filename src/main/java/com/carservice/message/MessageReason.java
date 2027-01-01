package com.carservice.message;

/** Why a message has failed, which are the first two, or was not sent at all. */
public enum MessageReason {
    ADDRESS_REFUSED,
    GAVE_UP,
    /** It was no longer true, or the shop does not send it any more. */
    CHANGED,
    /** No consent any more. */
    STOPPED,
    SHOP_LIMIT,
    CUSTOMER_LIMIT,
    /** It may have been sent before the database was restored. */
    RESTORED,
    /** The shop was suspended or its number costs extra. It is still true, so somebody has to call. */
    NOT_ALLOWED
}
