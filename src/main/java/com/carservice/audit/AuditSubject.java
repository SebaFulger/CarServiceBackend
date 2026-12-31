package com.carservice.audit;

/** What an entry is about. Complete for the same reason as {@link AuditAction}. */
public enum AuditSubject {
    SHOP,
    USER,
    INVITATION,
    CUSTOMER,
    VEHICLE,
    SERVICE_RECORD,
    JOB_TEMPLATE,
    ATTACHMENT,
    SHARE_LINK,
    /** Time off too. Nothing writes it yet: this release has to read it after a rollback (ADR 0007). */
    APPOINTMENT
}
