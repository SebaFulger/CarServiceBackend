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
    /** Time off too. */
    APPOINTMENT
}
