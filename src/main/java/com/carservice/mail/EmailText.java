package com.carservice.mail;

import java.util.Locale;

/** The texts, each in one file for every language under {@code resources/emails}. */
public enum EmailText {
    CONFIRM_REGISTRATION,
    REGISTRATION_WITH_ACCOUNT,
    RESET_PASSWORD,
    CONFIRM_EMAIL,
    NEW_EMAIL_WITH_ACCOUNT,
    EMAIL_CHANGED,
    INVITATION,
    INVITATION_WITH_ACCOUNT,
    SHOP_CLOSED,
    CUSTOMER_ERASED,
    ACCOUNT_DELETED;

    String fileName() {
        return name().toLowerCase(Locale.ROOT).replace('_', '-') + ".txt";
    }
}
