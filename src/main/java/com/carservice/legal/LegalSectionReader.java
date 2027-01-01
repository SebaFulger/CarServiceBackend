package com.carservice.legal;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/** Puts lines together to sections. Strict, because whatever it did not understand would be shown to people as it is. */
final class LegalSectionReader {

    private static final Pattern HEADING = Pattern.compile("#{2,3} (.+)");
    private static final Pattern TABLE_ROW = Pattern.compile("\\| (.+) \\|");
    private static final Pattern BELOW_THE_HEADER = Pattern.compile("\\|(-{3,}\\|)+");
    private static final String ENTRY = "- ";

    /** More of Markdown or HTML than this reads. */
    private static final Pattern UNKNOWN = Pattern.compile("^[#|>*?\\s-]|^\\d+\\. |\\*\\*|]\\(|[<`]");

    private final List<LegalSection> sections = new ArrayList<>();
    private @Nullable String heading;
    private List<LegalBlock> blocks = new ArrayList<>();
    private List<String> entries = new ArrayList<>();
    private List<String> table = new ArrayList<>();

    void read(String line) {
        var newHeading = HEADING.matcher(line);
        if (line.startsWith(ENTRY)) {
            endTable();
            entries.add(known(line.substring(ENTRY.length())));
        } else if (line.startsWith("|")) {
            endList();
            table.add(line);
        } else {
            endList();
            endTable();
            if (newHeading.matches()) {
                endSection();
                heading = known(newHeading.group(1));
            } else if (!line.isEmpty()) {
                blocks.add(LegalBlock.paragraph(known(line)));
            }
        }
    }

    List<LegalSection> finish() {
        endList();
        endTable();
        endSection();
        return List.copyOf(sections);
    }

    private void endList() {
        if (!entries.isEmpty()) {
            blocks.add(LegalBlock.list(entries));
            entries = new ArrayList<>();
        }
    }

    private void endTable() {
        if (table.isEmpty()) {
            return;
        }
        if (table.size() < 2 || !BELOW_THE_HEADER.matcher(table.get(1)).matches()) {
            throw new IllegalStateException("A table without a header: " + table.getFirst());
        }
        List<List<String>> rows = new ArrayList<>();
        for (int i = 0; i < table.size(); i++) {
            if (i != 1) {
                rows.add(cellsOf(table.get(i)));
            }
        }
        int width = table.get(1).length() - table.get(1).replace("|", "").length() - 1;
        if (rows.stream().anyMatch(row -> row.size() != width)) {
            throw new IllegalStateException("A table with rows of different width: " + table.getFirst());
        }
        blocks.add(LegalBlock.table(rows.getFirst(), List.copyOf(rows.subList(1, rows.size()))));
        table = new ArrayList<>();
    }

    private static List<String> cellsOf(String line) {
        var row = TABLE_ROW.matcher(line);
        if (!row.matches()) {
            throw new IllegalStateException("Not a row of a table: " + line);
        }
        return Arrays.stream(row.group(1).split(" \\| ", -1))
                .map(LegalSectionReader::known)
                .toList();
    }

    private void endSection() {
        if (heading != null || !blocks.isEmpty()) {
            sections.add(new LegalSection(heading, blocks));
            blocks = new ArrayList<>();
        }
    }

    private static String known(String text) {
        if (UNKNOWN.matcher(text).find()) {
            throw new IllegalStateException("Nobody could read this: " + text);
        }
        return text;
    }
}
