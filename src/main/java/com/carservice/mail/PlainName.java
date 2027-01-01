package com.carservice.mail;

import java.text.Normalizer;
import java.util.regex.Pattern;

/**
 * A name that people chose, as it may stand in an email of ours. Mail programs turn "Auto-Moto.ro" into a link, and the
 * recipient is a stranger to whoever chose the name (ADR 0012).
 */
public final class PlainName {

    private static final Pattern NOT_PLAIN = Pattern.compile("[^\\p{L}\\p{Nd}&'+-]+");
    private static final Pattern MANY_DIGITS = Pattern.compile("\\p{Nd}(?:[^\\p{L}\\p{Nd}]*\\p{Nd}){3,}");
    private static final int MAX_LENGTH = 60;
    private static final String NOTHING = "…";

    private PlainName() {}

    public static String of(String name) {
        // Composed first, because a mark that stands apart from its letter would become a space.
        String composed = Normalizer.normalize(name, Normalizer.Form.NFC);
        String plain = NOT_PLAIN.matcher(composed).replaceAll(" ").strip();
        if (plain.isEmpty()) {
            return NOTHING;
        }
        return plain.codePointCount(0, plain.length()) <= MAX_LENGTH
                ? plain
                : plain.substring(0, plain.offsetByCodePoints(0, MAX_LENGTH)).strip();
    }

    /**
     * For a message to people who have never seen us, in the name of a shop. Whoever registers could write a sentence with a
     * phone number, which phones turn into something to tap. So every group of more than three digits goes as a whole, whatever
     * stands between them: "Ulei 5W-30" stays, and "Revizie 60 000" becomes "Revizie" (ADR 0024).
     */
    public static String toStrangers(String name, int longest) {
        String plain = MANY_DIGITS.matcher(of(name)).replaceAll(" ");
        String clean = NOT_PLAIN.matcher(plain).replaceAll(" ").strip();
        if (clean.isEmpty()) {
            return NOTHING;
        }
        return clean.codePointCount(0, clean.length()) <= longest
                ? clean
                : clean.substring(0, clean.offsetByCodePoints(0, longest)).strip();
    }
}
