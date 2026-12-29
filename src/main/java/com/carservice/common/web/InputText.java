package com.carservice.common.web;

import java.util.Locale;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * The text rules of the contract: spaces around it do not count, and blank text counts as left out. Text in which nothing
 * can be seen is blank too, or a customer could be an empty row in the list.
 */
public final class InputText {

    /** Unicode has these as letters and as a symbol. They are drawn as nothing. */
    private static final Set<Integer> EMPTY_LETTERS = Set.of(0x115F, 0x1160, 0x2800, 0x3164, 0xFFA0);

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
        String trimmed = text.substring(start, end);
        return trimmed.codePoints().anyMatch(InputText::isVisible) ? trimmed : null;
    }

    /** For emails. The default locale would turn I into a dotless ı on a Turkish server. */
    public static @Nullable String lowercase(@Nullable String text) {
        return text == null ? null : text.toLowerCase(Locale.ROOT);
    }

    private static boolean isVisible(int codePoint) {
        return switch (Character.getType(codePoint)) {
            case Character.SPACE_SEPARATOR,
                    Character.LINE_SEPARATOR,
                    Character.PARAGRAPH_SEPARATOR,
                    Character.CONTROL,
                    Character.FORMAT,
                    Character.NON_SPACING_MARK,
                    Character.ENCLOSING_MARK,
                    Character.PRIVATE_USE,
                    Character.UNASSIGNED -> false;
            default -> !EMPTY_LETTERS.contains(codePoint);
        };
    }

    /** Includes the non-breaking space, which text pasted from a web page often brings along. */
    private static boolean isSpace(char c) {
        return Character.isWhitespace(c) || Character.isSpaceChar(c);
    }
}
