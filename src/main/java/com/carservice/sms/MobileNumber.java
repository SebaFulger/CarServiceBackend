package com.carservice.sms;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A number that can get an SMS: a Romanian mobile one, however people have written it. */
public final class MobileNumber {

    private static final Pattern OTHER_THAN_DIGITS = Pattern.compile("[^0-9+]");
    private static final Pattern MOBILE = Pattern.compile("(?:\\+4|004|4)?(07[0-9]{8})");

    private MobileNumber() {}

    /** @return as {@code +40} and nine digits, or empty for a landline and for a number abroad */
    public static Optional<String> find(String phone) {
        Matcher mobile = MOBILE.matcher(OTHER_THAN_DIGITS.matcher(phone).replaceAll(""));
        return mobile.matches() ? Optional.of("+4" + mobile.group(1)) : Optional.empty();
    }
}
