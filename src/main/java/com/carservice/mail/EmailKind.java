package com.carservice.mail;

/** Why an email is on its way. What it says is decided when it is sent. */
public enum EmailKind {
    REGISTRATION,
    PASSWORD_RESET,
    EMAIL_CHANGE,
    EMAIL_CHANGED,
    INVITATION
}
