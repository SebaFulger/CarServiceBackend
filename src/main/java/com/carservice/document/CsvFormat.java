package com.carservice.document;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/**
 * CSV as spreadsheets in Romania open it: in columns, with diacritics and with numbers they can add up. Days are written
 * as 2026-01-15, which every spreadsheet knows as a day.
 */
final class CsvFormat {

    /** Without it Excel takes the file for one of the old encodings. */
    private static final String BYTE_ORDER_MARK = "\uFEFF";

    private static final String SEPARATOR = ";";
    private static final String END_OF_LINE = "\r\n";

    /** A spreadsheet would run it as a formula, which can send the whole sheet to somebody. */
    private static final Pattern STARTS_LIKE_A_FORMULA = Pattern.compile("^[=+\\-@\\t\\r\\n].*", Pattern.DOTALL);

    private final Wording words;
    private final ZoneId zone;

    CsvFormat(Wording words, ZoneId zone) {
        this.words = words;
        this.zone = zone;
    }

    byte[] head(List<DocumentText> columns) {
        return (BYTE_ORDER_MARK + line(columns.stream().map(words::of).toList())).getBytes(StandardCharsets.UTF_8);
    }

    byte[] lines(List<? extends ExportRow> rows) {
        return rows.stream()
                .map(row -> line(row.cells(words, zone)))
                .collect(Collectors.joining())
                .getBytes(StandardCharsets.UTF_8);
    }

    private String line(List<? extends @Nullable Object> cells) {
        return cells.stream().map(this::cell).collect(Collectors.joining(SEPARATOR)) + END_OF_LINE;
    }

    private String cell(@Nullable Object value) {
        return switch (value) {
            case null -> "";
            case String text -> quoted(text);
            case BigDecimal amount -> words.plainNumber(amount);
            default -> value.toString();
        };
    }

    /** Always in quotes, so that no comma or line break in it can begin a cell of its own. */
    private static String quoted(String text) {
        String harmless = STARTS_LIKE_A_FORMULA.matcher(text).matches() ? "'" + text : text;
        return '"' + harmless.replace("\"", "\"\"") + '"';
    }
}
