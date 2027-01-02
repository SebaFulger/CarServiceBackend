package com.carservice.common;

/** Loose on purpose: people write phone numbers in many ways, and the application never dials one. */
public final class PhoneFormat {

    public static final String REGEX = "^[0-9+()./ -]{5,30}$";

    private PhoneFormat() {}
}
