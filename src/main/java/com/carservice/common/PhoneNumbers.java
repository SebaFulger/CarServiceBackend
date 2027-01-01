package com.carservice.common;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The numbers in one phone field. People write two into it, such as "0744 123 456 / 0745 111 222", and a slash stands inside
 * of a number just as often: "0744/123456". So only what has the length of a number is one.
 *
 * @param numbers in the order of the field, with their digits and a plus
 * @param clean whether there is nothing else, so that nobody can doubt which digits belong together
 */
public record PhoneNumbers(List<String> numbers, boolean clean) {

    private static final Pattern NEVER_IN_A_NUMBER = Pattern.compile("[^0-9+()./ -]+");

    /** One mark at most is left between two digits. */
    private static final String MARK = "[ /]?";

    /** Two can follow each other without anything in between. */
    private static final String END = "(?=[^0-9]|$|0[0-9]{9}(?:[^0-9]|$))";

    /** Ten digits with a zero in front, or the same after +4. Some put that zero into brackets: +40 (0)744 123 456. */
    private static final String ROMANIAN = spaced("(?:(?:\\+|0_0_)?_4_(?:0_(?=0))?)?0(?:_[0-9]){9}") + END;

    private static final String FOREIGN = "(?:\\+|00) ?[1-9](?: ?[0-9]){6,14}" + END;

    private static final Pattern NUMBER = Pattern.compile(ROMANIAN + "|" + FOREIGN);

    /** What looks like the start of a number that costs extra, with enough digits behind it. */
    private static final Pattern PREMIUM_SOMEWHERE =
            Pattern.compile(spaced("(?<![0-9])(?:(?:\\+|0_0)?_4_0_(?:0_)?|0_)9_0(?:_[0-9]){7}"));

    private static final Pattern ZERO_IN_BRACKETS = Pattern.compile("^(?:\\+|00)?40(?=0[0-9]{9}$)");

    private static final int LONGEST = 15;
    private static final int SHORTEST = 5;

    public static PhoneNumbers in(String field) {
        List<String> numbers = new ArrayList<>();
        boolean clean = true;
        for (String part : partsOf(field)) {
            Matcher number = NUMBER.matcher(part);
            int from = 0;
            while (from < part.length()) {
                if (number.region(from, part.length()).lookingAt()) {
                    numbers.add(digitsOf(number.group()));
                    from = number.end();
                } else {
                    clean &= isMark(part.charAt(from));
                    from = nextGroup(from, part);
                }
            }
        }
        return new PhoneNumbers(List.copyOf(numbers), clean);
    }

    /**
     * The first one that somebody can call, and never two in one. Empty for a long row of digits in which nobody can find a
     * number.
     */
    public static Optional<String> firstToCall(String field) {
        return in(field).numbers().stream()
                .map(number -> ZERO_IN_BRACKETS.matcher(number).replaceFirst(""))
                .findFirst()
                .or(() -> partsOf(field).stream()
                        .map(PhoneNumbers::shortNumber)
                        .filter(digits -> digits.length() >= SHORTEST && digits.length() <= LONGEST)
                        .findFirst());
    }

    /** Whether one of them costs whoever calls it extra, also if it hides between others. */
    boolean havePremium(String field) {
        if (numbers.stream().anyMatch(PhoneKey::beginsAsPremium)) {
            return true;
        }
        // Inside of a Romanian number 090 means nothing, as in 0744 090 123. Elsewhere a reader may take it for a
        // start.
        boolean nothingElse = clean && numbers.stream().allMatch(number -> number.matches("(?:(?:\\+|00)?4)?0.*"));
        return !nothingElse
                && partsOf(field).stream()
                        .anyMatch(part -> PREMIUM_SOMEWHERE.matcher(part).find());
    }

    /** With "_" for a mark that may be there. */
    private static String spaced(String pattern) {
        return pattern.replace("_", MARK);
    }

    private static List<String> partsOf(String field) {
        return NEVER_IN_A_NUMBER
                .splitAsStream(field)
                .map(part -> part.replaceAll("[(). -]+", " ").replaceAll(" ?/[ /]*", "/"))
                .map(String::strip)
                .filter(part -> !part.isEmpty())
                .toList();
    }

    /** One that lacks a digit, or has only a few: the shop has typed it, and there is no other. */
    private static String shortNumber(String part) {
        String beforeSlash = digitsOf(part.split("/", 2)[0]);
        return beforeSlash.length() >= SHORTEST ? beforeSlash : digitsOf(part);
    }

    private static String digitsOf(String part) {
        return part.replaceAll("[ /]", "");
    }

    private static boolean isMark(char letter) {
        return letter == ' ' || letter == '/';
    }

    private static int nextGroup(int from, String part) {
        int next = from + 1;
        while (!isMark(part.charAt(from)) && next < part.length() && Character.isDigit(part.charAt(next))) {
            next++;
        }
        return next;
    }
}
