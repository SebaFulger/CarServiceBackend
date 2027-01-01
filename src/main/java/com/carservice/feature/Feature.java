package com.carservice.feature;

/** What a platform admin can switch off for everybody without a deploy. Off does what the missing setting does (ADR 0030). */
public enum Feature {
    REGISTRATION,
    CUSTOMER_MESSAGES,
    SMS,
    UPLOADS,
    PHONE_NOTIFICATIONS
}
