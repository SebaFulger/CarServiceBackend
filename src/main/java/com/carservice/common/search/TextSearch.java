package com.carservice.common.search;

import jakarta.persistence.criteria.AbstractQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Subquery;
import java.util.Arrays;
import java.util.List;
import org.hibernate.query.criteria.HibernateCriteriaBuilder;

/** Search over the generated {@code search_text} columns, which hold lowercase text without diacritics. */
public final class TextSearch {

    private TextSearch() {}

    /** Every word has to appear in at least one of the columns. Text without any word finds nothing. */
    @SafeVarargs
    public static Predicate matches(
            CriteriaBuilder cb, AbstractQuery<?> query, String text, Expression<String>... searchTexts) {
        List<String> words = SearchWords.in(text);
        if (words.isEmpty()) {
            return cb.disjunction();
        }
        return cb.and(words.stream()
                .map(word -> appearsIn(cb, query, word, searchTexts))
                .toArray(Predicate[]::new));
    }

    @SafeVarargs
    private static Predicate appearsIn(
            CriteriaBuilder cb, AbstractQuery<?> query, String word, Expression<String>... searchTexts) {
        // Bound instead of written into the statement, which ends up in logs: people mostly search for names.
        Expression<String> typed = ((HibernateCriteriaBuilder) cb).value(word);
        // Once for the statement. By itself PostgreSQL would work out the key of the word again for every row it reads.
        Subquery<String> key = query.subquery(String.class);
        key.select(cb.function("search_key", String.class, typed));
        Expression<String> pattern = cb.concat(cb.concat("%", key), "%");
        return cb.or(Arrays.stream(searchTexts)
                .map(searchText -> cb.like(searchText, pattern))
                .toArray(Predicate[]::new));
    }
}
