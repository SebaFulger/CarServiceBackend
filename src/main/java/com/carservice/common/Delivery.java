package com.carservice.common;

/** What a provider has said to a message for a customer, whichever way it goes (ADR 0023). */
public enum Delivery {
    ACCEPTED,
    /** This address will never work. */
    REFUSED_FOR_GOOD,
    /** It was not taken for certain, so it may be tried again. */
    REFUSED_FOR_NOW,
    /** It may have been taken, so it must not be tried again. */
    NO_ANSWER;

    /** Then it must not leave again, and an SMS may be billed. */
    public boolean mayHaveLeft() {
        return this == ACCEPTED || this == NO_ANSWER;
    }
}
