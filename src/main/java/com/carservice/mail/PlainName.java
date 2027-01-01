package com.carservice.mail;

import java.text.Normalizer;
import java.util.List;
import java.util.regex.Pattern;

/**
 * A name that people chose, as it may stand in an email of ours. Mail programs turn "Auto-Moto.ro" into a link, and the
 * recipient is a stranger to whoever chose the name (ADR 0012).
 */
public final class PlainName {

    private static final Pattern NOT_PLAIN = Pattern.compile("[^\\p{L}\\p{Nd}&'+-]+");
    /** With the unit of kilometres behind them, which says nothing on its own. */
    private static final Pattern MANY_DIGITS = Pattern.compile(
            "(?<digits>\\p{Nd}(?:[^\\p{L}\\p{Nd}]*\\p{Nd}){3,})(?:[^\\p{L}\\p{Nd}]*km(?![\\p{L}\\p{Nd}]))?",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern YEAR = Pattern.compile("199[0-9]|20[0-9]{2}");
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
        return shorten(plain, MAX_LENGTH);
    }

    /** At the end of a word, unless more than half of it would go. */
    private static String shorten(String plain, int longest) {
        if (plain.codePointCount(0, plain.length()) <= longest) {
            return plain;
        }
        int end = plain.offsetByCodePoints(0, longest);
        int lastWord = plain.lastIndexOf(' ', end);
        return plain.substring(0, lastWord > end / 2 ? lastWord : end).strip();
    }

    /**
     * For a message to people who have never seen us, in the name of a shop. Whoever registers could write a sentence with a
     * phone number, which phones turn into something to tap. So every group of more than three digits goes as a whole, whatever
     * stands between them: "Ulei 5W-30" stays, and "Revizie 60 000 km" becomes "Revizie". Only one year may stay, because many
     * shops are called like "Auto 2000" (ADR 0024).
     */
    public static String toStrangers(String name, int longest) {
        String typed = of(name);
        List<String> numbers = MANY_DIGITS
                .matcher(typed)
                .results()
                .map(found -> found.group("digits"))
                .toList();
        boolean oneYear =
                numbers.size() == 1 && YEAR.matcher(numbers.getFirst()).matches();
        String plain = oneYear ? typed : MANY_DIGITS.matcher(typed).replaceAll(" ");
        String clean = NOT_PLAIN.matcher(plain).replaceAll(" ").strip();
        if (clean.isEmpty()) {
            return NOTHING;
        }
        return shorten(clean, longest);
    }
}
