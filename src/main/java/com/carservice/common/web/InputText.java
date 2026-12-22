package com.carservice.common.web;

import java.util.Locale;
import org.jspecify.annotations.Nullable;

/** The text rules of the contract: spaces around it do not count, and blank text counts as left out. */
public final class InputText {

    private InputText() {}

    static @Nullable String trimToNull(String text) {
        int start = 0;
        int end = text.length();
        while (start < end && isSpace(text.charAt(start))) {
            start++;
        }
        while (end > start && isSpace(text.charAt(end - 1))) {
            end--;
        }
        return start == end ? null : text.substring(start, end);
    }

    /** For emails. The default locale would turn I into a dotless ı on a Turkish server. */
    public static @Nullable String lowercase(@Nullable String text) {
        return text == null ? null : text.toLowerCase(Locale.ROOT);
    }

    /** Includes the non-breaking space, which text pasted from a web page often brings along. */
    private static boolean isSpace(char c) {
        return Character.isWhitespace(c) || Character.isSpaceChar(c);
    }
}
