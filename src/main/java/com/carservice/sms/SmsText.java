package com.carservice.sms;

import java.text.Normalizer;
import java.util.regex.Pattern;

/**
 * Text in the letters that every phone knows. A single other one, such as an ă, would leave 70 characters for a part instead
 * of 160, and each part costs money.
 */
public final class SmsText {

    private static final Pattern MARKS = Pattern.compile("\\p{M}+");

    /** What ASCII and the GSM alphabet share. Some of ASCII is missing there, and some counts twice, such as brackets. */
    private static final Pattern ANYTHING_ELSE = Pattern.compile("[^A-Za-z0-9@$_!\"#%&'()*+,./:;<=>?-]+");

    private static final int ONE_PART = 160;

    /** Each of two has some characters less, because the phone has to put them together. */
    private static final int TWO_PARTS = 306;

    private SmsText() {}

    /** Without the marks on letters, and with one space for whatever is still no plain letter. */
    public static String plain(String text) {
        String bare =
                MARKS.matcher(Normalizer.normalize(text, Normalizer.Form.NFD)).replaceAll("");
        return ANYTHING_ELSE.matcher(bare).replaceAll(" ");
    }

    /**
     * How many SMS the provider bills.
     *
     * @param text from {@link #plain}
     * @throws IllegalStateException if there are more than two, which no text of ours needs
     */
    public static int partsOf(String text) {
        if (text.length() > TWO_PARTS) {
            throw new IllegalStateException("An SMS of " + text.length() + " characters");
        }
        return text.length() > ONE_PART ? 2 : 1;
    }
}
