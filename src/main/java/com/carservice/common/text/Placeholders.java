package com.carservice.common.text;

import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Names in braces, as in {@code {shop}}, that stand for something else each time a text of ours is used. */
public final class Placeholders {

    private static final Pattern NAME = Pattern.compile("\\{(\\w+)}");
    private static final Pattern SPACES = Pattern.compile("\\s+");

    private Placeholders() {}

    /** Each value stays within its line, so that a name cannot pass for a paragraph of ours. */
    public static String fill(String text, Map<String, String> values) {
        return NAME.matcher(text).replaceAll(found -> {
            String value = Optional.ofNullable(values.get(found.group(1)))
                    .orElseThrow(() -> new IllegalStateException("No value for " + found.group()));
            return Matcher.quoteReplacement(SPACES.matcher(value).replaceAll(" "));
        });
    }
}
