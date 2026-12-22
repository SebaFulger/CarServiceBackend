package com.carservice.common.search;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import java.util.Arrays;
import java.util.List;

/** Search over the generated {@code search_text} columns, which hold lowercase text without diacritics. */
public final class TextSearch {

    private TextSearch() {}

    /** Every word has to appear in at least one of the columns. Text without any word finds nothing. */
    @SafeVarargs
    public static Predicate matches(CriteriaBuilder cb, String text, Expression<String>... searchTexts) {
        List<String> words = SearchWords.in(text);
        if (words.isEmpty()) {
            return cb.disjunction();
        }
        return cb.and(
                words.stream().map(word -> appearsIn(cb, word, searchTexts)).toArray(Predicate[]::new));
    }

    @SafeVarargs
    private static Predicate appearsIn(CriteriaBuilder cb, String word, Expression<String>... searchTexts) {
        Expression<String> key = cb.function("search_key", String.class, cb.literal(word));
        Expression<String> pattern = cb.concat(cb.concat("%", key), "%");
        return cb.or(Arrays.stream(searchTexts)
                .map(searchText -> cb.like(searchText, pattern))
                .toArray(Predicate[]::new));
    }
}
