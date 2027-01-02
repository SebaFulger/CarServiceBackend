package com.carservice.common.web;

import java.util.Comparator;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Of a phone app. Compared number by number, so that 1.10.0 comes after 1.9.0. */
record AppVersion(int major, int minor, int patch) implements Comparable<AppVersion> {

    private static final Pattern FORMAT = Pattern.compile("([0-9]{1,6})\\.([0-9]{1,6})\\.([0-9]{1,6})");

    private static final Comparator<AppVersion> ORDER = Comparator.comparingInt(AppVersion::major)
            .thenComparingInt(AppVersion::minor)
            .thenComparingInt(AppVersion::patch);

    /** Empty unless it is three numbers. */
    static Optional<AppVersion> parse(String text) {
        Matcher numbers = FORMAT.matcher(text);
        return numbers.matches()
                ? Optional.of(new AppVersion(
                        Integer.parseInt(numbers.group(1)),
                        Integer.parseInt(numbers.group(2)),
                        Integer.parseInt(numbers.group(3))))
                : Optional.empty();
    }

    /** For the settings: Spring looks for a public method of this name. The API does not start with anything else. */
    public static AppVersion valueOf(String text) {
        return parse(text)
                .orElseThrow(() -> new IllegalArgumentException("A version has three numbers, such as 1.4.0"));
    }

    @Override
    public int compareTo(AppVersion other) {
        return ORDER.compare(this, other);
    }
}
