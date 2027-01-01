package com.carservice.common;

import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/** Phone numbers as they can be compared, however people write them. The function phone_key() in the database says the same. */
public final class PhoneKey {

    private static final Pattern NOT_A_DIGIT = Pattern.compile("[^0-9]");
    private static final Pattern ROMANIA = Pattern.compile("^(00)?40(?=[0-9]{9}$)");

    /** Romanian numbers that cost whoever calls them extra, also as in +40 (0)900. */
    private static final Pattern PREMIUM = Pattern.compile("^((00)?400?|0)90.*");

    private PhoneKey() {}

    /** Such as 0744123456 for "+40 744 123 456". */
    public static String of(String phone) {
        return ROMANIA.matcher(digits(phone)).replaceFirst("0");
    }

    /** Whether a number costs extra that begins like one, whatever is behind it. */
    static boolean beginsAsPremium(String phone) {
        return PREMIUM.matcher(digits(phone)).matches();
    }

    /** Any of the numbers, because people write two into one field. */
    public static boolean isPremium(@Nullable String phone) {
        return phone != null
                && (beginsAsPremium(phone) || PhoneNumbers.in(phone).havePremium(phone));
    }

    private static String digits(String phone) {
        return NOT_A_DIGIT.matcher(phone).replaceAll("");
    }
}
