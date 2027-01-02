package com.carservice.legal;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;

/** Companies that get data only if this server is set up for them. A line of a text that begins with {@code ?sms} names one. */
public enum Processor {
    SMS,
    APPLE,
    GOOGLE,
    STORAGE,
    BACKUPS,
    ERRORS;

    static Optional<Processor> named(String condition) {
        return Arrays.stream(values())
                .filter(processor -> processor.name().toLowerCase(Locale.ROOT).equals(condition))
                .findFirst();
    }
}
