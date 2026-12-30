package com.carservice.mail;

/**
 * Why an email is on its way. What it says is decided when it is sent.
 *
 * <p>Kinds never count together: three registrations by a stranger must not stop a new password (ADR 0012).
 */
public enum EmailKind {
    REGISTRATION(Limit.BY_ADDRESS),
    PASSWORD_RESET(Limit.BY_ADDRESS),
    EMAIL_CHANGE(Limit.BY_PERSON_AND_ADDRESS),
    EMAIL_CHANGED(Limit.NONE),
    INVITATION(Limit.BY_SHOP_AND_ADDRESS),
    SHOP_CLOSED(Limit.NONE),
    CUSTOMER_ERASED(Limit.NONE),
    ACCOUNT_DELETED(Limit.NONE);

    private final Limit limit;

    EmailKind(Limit limit) {
        this.limit = limit;
    }

    Limit limit() {
        return limit;
    }

    enum Limit {
        /**
         * Anyone can ask, so what is too much is dropped without a word. The last one that was sent still has a link
         * that works.
         */
        BY_ADDRESS,

        /** A shop asks, and is refused by {@link EmailQueue#requireRoom} before anything changes. */
        BY_SHOP_AND_ADDRESS,

        /** The same for a person. Counted for the shop, one colleague could stop all others. */
        BY_PERSON_AND_ADDRESS,

        /** A notice of something that has happened. Whoever it warns has to get it, whatever else they were sent. */
        NONE
    }
}
