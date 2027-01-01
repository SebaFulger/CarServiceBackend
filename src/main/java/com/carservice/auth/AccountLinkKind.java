package com.carservice.auth;

/** What the link in an email does to the account it was sent to. */
enum AccountLinkKind {
    RESET_PASSWORD,
    CHANGE_EMAIL
}
