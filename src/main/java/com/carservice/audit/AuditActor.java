package com.carservice.audit;

/** Who did it. Complete for the same reason as {@link AuditAction}. */
enum AuditActor {
    USER,
    SYSTEM,
    PLATFORM_ADMIN,
    /** Somebody with the link in a message. Nothing writes it yet: this release has to read it after a rollback (ADR 0007). */
    CUSTOMER
}
