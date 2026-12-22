package com.carservice.common.web;

import java.time.LocalDate;
import java.util.UUID;
import java.util.regex.Pattern;

/** The one accepted spelling of ids and dates, the same in a body, a path and a query. */
final class StandardFormats {

    private static final Pattern UUID_TEXT = Pattern.compile("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}");

    /** Java also reads years with more digits, which PostgreSQL cannot store. */
    private static final Pattern DATE_TEXT = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");

    private StandardFormats() {}

    static UUID uuid(String text) {
        require(UUID_TEXT, text);
        return UUID.fromString(text);
    }

    static LocalDate date(String text) {
        require(DATE_TEXT, text);
        return LocalDate.parse(text);
    }

    private static void require(Pattern format, String text) {
        if (!format.matcher(text).matches()) {
            throw new IllegalArgumentException("Not in the standard format");
        }
    }
}
