package com.carservice.mail;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * A name that people chose, as it may stand in an email of ours. Mail programs turn "Auto-Moto.ro" into a link, and the
 * recipient is a stranger to whoever chose the name (ADR 0012).
 */
public final class PlainName {

    private static final Pattern NOT_PLAIN = Pattern.compile("[^\\p{L}\\p{Nd}&'+-]+");
    private static final int MAX_LENGTH = 60;

    private PlainName() {}

    public static String of(String name) {
        // Composed first, because a mark that stands apart from its letter would become a space.
        String composed = Normalizer.normalize(name, Normalizer.Form.NFC);
        String plain = NOT_PLAIN.matcher(composed).replaceAll(" ").strip();
        if (plain.isEmpty()) {
            return "…";
        }
        return plain.codePointCount(0, plain.length()) <= MAX_LENGTH
                ? plain
                : plain.substring(0, plain.offsetByCodePoints(0, MAX_LENGTH)).strip();
    }

    /** Of a street and a town. The commas stay, because each has a space behind it and so makes no link. */
    public static String ofPlace(String place) {
        return Arrays.stream(place.split(","))
                .filter(part -> !part.isBlank())
                .map(PlainName::of)
                .collect(Collectors.joining(", "));
    }
}
