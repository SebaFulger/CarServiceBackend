package com.carservice.common.web;

/** The text rule of the contract: spaces around it do not count, and blank text counts as left out. */
final class InputText {

    private InputText() {}

    static String trimToNull(String text) {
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

    /** Includes the non-breaking space, which text pasted from a web page often brings along. */
    private static boolean isSpace(char c) {
        return Character.isWhitespace(c) || Character.isSpaceChar(c);
    }
}
