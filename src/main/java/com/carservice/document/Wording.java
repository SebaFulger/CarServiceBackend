package com.carservice.document;

import com.carservice.common.Language;
import com.carservice.common.text.Texts;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/** The words of one document, and how it writes days and numbers. */
final class Wording {

    private final Language language;
    private final Texts<DocumentText> texts;
    private final Locale locale;
    private final DateTimeFormatter days;
    private final char decimalSeparator;
    private final NumberFormat amounts;
    private final NumberFormat quantities;
    private final NumberFormat wholeNumbers;

    Wording(Language language, Texts<DocumentText> texts) {
        this.language = language;
        this.texts = texts;
        this.locale = language.locale();
        this.days = DateTimeFormatter.ofPattern(language == Language.RO ? "dd.MM.yyyy" : "d MMM yyyy", locale);
        this.decimalSeparator = DecimalFormatSymbols.getInstance(locale).getDecimalSeparator();
        this.amounts = new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(locale));
        // Without groups: "1.500" could be a thousand and a half, or one and a half.
        this.quantities = new DecimalFormat("0.###", DecimalFormatSymbols.getInstance(locale));
        this.wholeNumbers = new DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(locale));
    }

    Locale locale() {
        return locale;
    }

    String of(DocumentText text) {
        return texts.in(language, text);
    }

    /** Of a value from a fixed list, such as FUEL_DIESEL for DIESEL. */
    @Nullable
    String of(String list, @Nullable Enum<?> value) {
        return value == null ? null : of(DocumentText.valueOf(list + "_" + value.name()));
    }

    /** For "Page 2 of 5". */
    String page(int number, int count) {
        return of(DocumentText.PAGE_OF)
                .replace("{page}", String.valueOf(number))
                .replace("{pages}", String.valueOf(count));
    }

    String day(LocalDate day) {
        return days.format(day);
    }

    String amount(BigDecimal amount) {
        return amounts.format(amount);
    }

    String quantity(BigDecimal quantity) {
        return quantities.format(quantity);
    }

    /** As a spreadsheet of this language reads it, so without groups. */
    String plainNumber(BigDecimal number) {
        String text = number.toPlainString();
        return decimalSeparator == '.' ? text : text.replace('.', decimalSeparator);
    }

    String kilometres(int kilometres) {
        return wholeNumbers.format(kilometres) + " km";
    }
}
