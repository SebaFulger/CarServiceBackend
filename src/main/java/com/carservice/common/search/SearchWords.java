package com.carservice.common.search;

import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Splits what someone typed into a search box. Whatever is not a letter or a digit separates words, so "CJ-12-STF"
 * and "cj 12 stf" mean the same, and nothing is left that LIKE would take for a wildcard.
 */
public final class SearchWords {

    private static final Pattern SEPARATORS = Pattern.compile("[^\\p{L}\\p{Nd}]+");

    /**
     * "+40 744 123 456", "0040744123456" and "40744123456" are "0744 123 456" to whoever wrote the number down. The last
     * digit of the code is a zero as well, so the short form is also a part of a number that was stored with it.
     */
    private static final Pattern COUNTRY_CODE =
            Pattern.compile("""
            (?<![\\p{L}\\p{Nd}])
            (?: (?:\\+|00) SEP 4 SEP 0 SEP 0?+ SEP (?=[0-9])
              | 40 SEP (?=[0-9](?:SEP[0-9]){8}(?!SEP[0-9])) )
            """.replace("SEP", "[^\\p{L}\\p{Nd}]*+"), Pattern.COMMENTS);

    private SearchWords() {}

    public static List<String> in(String text) {
        String national = COUNTRY_CODE.matcher(text).replaceAll("0");
        return Arrays.stream(SEPARATORS.split(national))
                .filter(word -> !word.isEmpty())
                .toList();
    }
}
