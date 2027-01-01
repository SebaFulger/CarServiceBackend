package com.carservice.sms;

import com.carservice.common.PhoneNumbers;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A number that can get an SMS: a Romanian mobile one, however people have written it, also as +40 (0)744 123 456. */
public final class MobileNumber {

    private static final Pattern MOBILE = Pattern.compile("(?:(?:\\+|00)?40|\\+4|004|4)?(07[0-9]{8})");

    private MobileNumber() {}

    /**
     * @param phone as it is on the customer, also with two numbers. Then it is the first one that is mobile
     * @return as {@code +40} and nine digits. Empty for a landline and a number abroad, and if some digits belong to no number
     */
    public static Optional<String> find(String phone) {
        PhoneNumbers found = PhoneNumbers.in(phone);
        if (!found.clean()) {
            return Optional.empty();
        }
        return found.numbers().stream()
                .map(MOBILE::matcher)
                .filter(Matcher::matches)
                .map(mobile -> "+4" + mobile.group(1))
                .findFirst();
    }
}
