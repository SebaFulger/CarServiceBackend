package com.carservice.message;

/** How far a message is (ADR 0023). */
public enum MessageStatus {
    WAITING,
    /** Handed over, and nobody can say whether it was taken. Never sent again. */
    UNKNOWN,
    /** The provider has taken it. */
    SENT,
    FAILED,
    SKIPPED
}
