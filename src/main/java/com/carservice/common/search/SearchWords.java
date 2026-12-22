package com.carservice.common.search;

import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Splits what someone typed into a search box. Whatever is not a letter or a digit separates words, so "CJ-12-STF"
 * and "cj 12 stf" mean the same, and nothing is left that LIKE would take for a wildcard.
 */
final class SearchWords {

    private static final Pattern SEPARATORS = Pattern.compile("[^\\p{L}\\p{Nd}]+");

    private SearchWords() {}

    static List<String> in(String text) {
        return Arrays.stream(SEPARATORS.split(text))
                .filter(word -> !word.isEmpty())
                .toList();
    }
}
