package com.carservice.common.web;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import java.util.regex.Pattern;

/** The one accepted spelling of ids, dates and times, the same in a body, a path and a query. */
public final class StandardFormats {

    private static final Pattern UUID_TEXT = Pattern.compile("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}");

    /** Java also reads years with more digits, which PostgreSQL cannot store. */
    private static final Pattern DATE_TEXT = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");

    /** Java also reads seconds, which no clock in a shop shows. */
    public static final String TIME = "^([01][0-9]|2[0-3]):[0-5][0-9]$";

    private static final Pattern TIME_TEXT = Pattern.compile(TIME);

    private StandardFormats() {}

    static UUID uuid(String text) {
        require(UUID_TEXT, text);
        return UUID.fromString(text);
    }

    static LocalDate date(String text) {
        require(DATE_TEXT, text);
        return LocalDate.parse(text);
    }

    static LocalTime time(String text) {
        require(TIME_TEXT, text);
        return LocalTime.parse(text);
    }

    private static void require(Pattern format, String text) {
        if (!format.matcher(text).matches()) {
            throw new IllegalArgumentException("Not in the standard format");
        }
    }
}
