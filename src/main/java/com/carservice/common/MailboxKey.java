package com.carservice.common;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Email addresses as they can be compared, because one mailbox has many spellings (ADR 0024). The function mailbox_key() in the
 * database says the same. Messages go to the address as it was typed.
 */
public final class MailboxKey {

    private static final Pattern ADDRESS = Pattern.compile("([^@]+)@([^@]+)");
    private static final Pattern TAG = Pattern.compile("(.)[+].*", Pattern.DOTALL);
    private static final String GMAIL = "gmail.com";
    private static final String GMAIL_IN_GERMANY = "googlemail.com";

    private MailboxKey() {}

    /** Such as anapop@gmail.com for "Ana.Pop+service@googlemail.com". A phone number stays as it is. */
    public static String of(String address) {
        var parts = ADDRESS.matcher(address);
        if (!parts.matches()) {
            return address;
        }
        String name = TAG.matcher(parts.group(1).toLowerCase(Locale.ROOT)).replaceFirst("$1");
        String domain = parts.group(2).toLowerCase(Locale.ROOT);
        return domain.equals(GMAIL) || domain.equals(GMAIL_IN_GERMANY)
                ? name.replace(".", "") + "@" + GMAIL
                : name + "@" + domain;
    }
}
