package com.carservice.document;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.common.Language;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CsvFormatTest {

    private final CsvFormat romanian = format(Language.RO);
    private final CsvFormat english = format(Language.EN);

    @Test
    void beginsWithTheMarkThatTellsExcelAboutDiacritics() {
        byte[] head = romanian.head(List.of(DocumentText.LICENSE_PLATE, DocumentText.TOTAL));

        assertThat(head).startsWith(0xEF, 0xBB, 0xBF);
        assertThat(new String(head, StandardCharsets.UTF_8))
                .isEqualTo("\uFEFF\"Număr de înmatriculare\";\"Total\"\r\n");
    }

    @ParameterizedTest
    @ValueSource(strings = {"=1+1", "+40 744 123 456", "-2", "@x", "\t=1+1", "\r=1+1", "\n=1+1", "=\"a\nb"})
    void keepsWhatLooksLikeAFormulaAsText(String text) {
        assertThat(line(romanian, text)).startsWith("\"'" + text.charAt(0));
    }

    /** In quotes, so that no part of it is a cell of its own, whichever sign the spreadsheet expects between them. */
    @Test
    void keepsSignsOfTheFormatInsideTheirCell() {
        assertThat(line(romanian, "a;=1+1", "b,=1+1", "say \"no\"", "first\nsecond", "ăâîșț"))
                .isEqualTo("\"a;=1+1\";\"b,=1+1\";\"say \"\"no\"\"\";\"first\nsecond\";\"ăâîșț\"\r\n");
    }

    @Test
    void writesNumbersThatCanBeAddedUp() {
        Object[] cells = {new BigDecimal("1234567.50"), 125_000, LocalDate.of(2026, 1, 15), null};

        assertThat(line(romanian, cells)).isEqualTo("1234567,50;125000;2026-01-15;\r\n");
        assertThat(line(english, cells)).isEqualTo("1234567.50;125000;2026-01-15;\r\n");
    }

    private static String line(CsvFormat format, Object... cells) {
        return new String(format.lines(List.of(new Row(Arrays.asList(cells)))), StandardCharsets.UTF_8);
    }

    private static CsvFormat format(Language language) {
        return new CsvFormat(new DocumentTexts().in(language), ZoneId.of("Europe/Bucharest"));
    }

    private record Row(List<Object> values) implements ExportRow {
        @Override
        public UUID id() {
            return UUID.randomUUID();
        }

        @Override
        public List<Object> cells(Wording words, ZoneId zone) {
            return values;
        }
    }
}
