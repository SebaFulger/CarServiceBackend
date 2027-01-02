package com.carservice.legal;

import java.util.List;
import java.util.function.UnaryOperator;
import org.jspecify.annotations.Nullable;

/** Plain text, never HTML. A paragraph has a text, a list its items, and a table a header and rows of the same width. */
record LegalBlock(
        LegalBlockKind kind,
        @Nullable String text,
        @Nullable List<String> items,
        @Nullable List<String> header,
        @Nullable List<List<String>> rows) {

    static LegalBlock paragraph(String text) {
        return new LegalBlock(LegalBlockKind.PARAGRAPH, text, null, null, null);
    }

    static LegalBlock list(List<String> items) {
        return new LegalBlock(LegalBlockKind.LIST, null, items, null, null);
    }

    static LegalBlock table(List<String> header, List<List<String>> rows) {
        return new LegalBlock(LegalBlockKind.TABLE, null, null, header, rows);
    }

    LegalBlock with(UnaryOperator<String> change) {
        return switch (kind) {
            case PARAGRAPH -> paragraph(change.apply(text));
            case LIST -> list(items.stream().map(change).toList());
            case TABLE ->
                table(
                        header.stream().map(change).toList(),
                        rows.stream()
                                .map(row -> row.stream().map(change).toList())
                                .toList());
        };
    }
}
