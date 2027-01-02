package com.carservice.legal;

import java.time.LocalDate;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * One text as it is written: a version, a title, and lines in a small part of Markdown (ADR 0031). Names in braces are still
 * in it, and every line that only some servers need.
 */
record LegalFile(LocalDate version, String title, List<Line> lines) {

    /** What a lawyer still has to answer. */
    private static final String OPEN_QUESTION = "[De verificat";

    private static final Pattern VERSION = Pattern.compile("version: (\\d{4}-\\d{2}-\\d{2})");
    private static final Pattern CONDITION = Pattern.compile("\\?(\\S+) (.+)");
    private static final String TITLE = "# ";

    /** @param onlyWith who has to get data for this line to count, or null if it always does */
    record Line(@Nullable Processor onlyWith, String text) {

        static Line of(String written) {
            Matcher condition = CONDITION.matcher(written);
            return condition.matches()
                    ? new Line(
                            Processor.named(condition.group(1))
                                    .orElseThrow(() -> new IllegalStateException("No such condition: " + written)),
                            condition.group(2))
                    : new Line(null, written);
        }
    }

    /** @throws IllegalStateException for anything that the page could not show as it is meant */
    static LegalFile parse(String content) {
        List<String> written = content.lines().toList();
        Matcher version = VERSION.matcher(written.getFirst());
        if (!version.matches() || written.size() < 2 || !written.get(1).startsWith(TITLE)) {
            throw new IllegalStateException("A legal text begins with its version and its title");
        }
        var file = new LegalFile(
                LocalDate.parse(version.group(1)),
                written.get(1).substring(TITLE.length()),
                written.stream().skip(2).map(Line::of).toList());
        file.sections(processor -> true);
        return file;
    }

    List<LegalSection> sections(Predicate<Processor> used) {
        var reader = new LegalSectionReader();
        lines.stream()
                .filter(line -> line.onlyWith() == null || used.test(line.onlyWith()))
                .map(Line::text)
                .forEach(reader::read);
        return reader.finish();
    }

    boolean hasOpenQuestions() {
        return lines.stream().anyMatch(line -> line.text().contains(OPEN_QUESTION));
    }
}
