package com.carservice.audit;

/** What can happen to something in a shop. Complete, so that a release can read what a newer one has written. */
public enum AuditAction {
    CREATED,
    UPDATED,
    DELETED,
    ARCHIVED,
    RESTORED,
    ERASED,
    CUSTOMER_CHANGED,
    CUSTOMER_CORRECTED,
    MILEAGE_OVERRIDDEN,
    SIGNED_IN,
    PASSWORD_CHANGED,
    EMAIL_CHANGED,
    INVITATION_ACCEPTED,
    EXPORTED,
    SUSPENDED,
    REACTIVATED,
    CLOSED,
    /** Those of a shop to its customers, by a platform admin. */
    MESSAGES_BLOCKED,
    MESSAGES_ALLOWED
}
