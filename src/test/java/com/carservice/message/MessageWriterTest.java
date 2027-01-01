package com.carservice.message;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.common.Language;
import com.carservice.shop.Shop;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Every sentence that a customer can get, as docs/phase-5-plan.md has them for the lawyer. */
class MessageWriterTest {

    private static final LocalDate TODAY = LocalDate.of(2027, 1, 12);

    /** A Tuesday, 10:00 in Bucharest. */
    private static final Instant START = Instant.parse("2027-01-19T08:00:00Z");

    private final MessageWriter writer = new MessageWriter(new MessageProperties("", 9, 20, 5, 300, 30, 1000));

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "RO | INSPECTION | ITP-ul mașinii CJ12STF expiră pe 29.01.2027.",
                "RO | INSURANCE  | RCA-ul mașinii CJ12STF expiră pe 29.01.2027.",
                "RO | ROAD_TAX   | rovinieta mașinii CJ12STF expiră pe 29.01.2027.",
                "EN | INSPECTION | the ITP inspection of CJ12STF expires on 29 Jan 2027.",
                "EN | INSURANCE  | the RCA insurance of CJ12STF expires on 29 Jan 2027.",
                "EN | ROAD_TAX   | the road tax of CJ12STF expires on 29 Jan 2027."
            })
    void remindsOfPapers(Language language, MessageKind paper, String sentence) {
        var item = new DueItem(UUID.randomUUID(), UUID.randomUUID(), paper, LocalDate.of(2027, 1, 29));

        assertThat(writer.remindOf(item, "CJ12STF", 125_000, TODAY, shop(language)))
                .isEqualTo(sentence);
    }

    /** With an estimate that has passed only the kilometres of the car itself count: nobody knows how far they have gone. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "RO | 2027-01-20 | 2027-01-20 |        | 150000 | CJ12STF se apropie de Ulei și filtre (20.01.2027).",
                "RO | 2027-01-20 | 2027-01-25 | 152500 | 150000 | CJ12STF se apropie de Ulei și filtre (25.01.2027 sau 152.500 km).",
                "RO | 2027-01-05 |            | 152500 | 152499 | CJ12STF se apropie de Ulei și filtre (152.500 km).",
                "RO | 2027-01-05 |            | 152500 |        | CJ12STF se apropie de Ulei și filtre (152.500 km).",
                "RO | 2027-01-05 |            | 152500 | 152500 | CJ12STF a trecut de Ulei și filtre (152.500 km).",
                "RO | 2027-01-05 | 2027-01-05 | 152500 | 150000 | CJ12STF a trecut de Ulei și filtre (05.01.2027).",
                "RO | 2027-01-12 | 2027-01-12 |        | 150000 | CJ12STF se apropie de Ulei și filtre (12.01.2027).",
                "EN | 2027-01-20 | 2027-01-20 |        | 150000 | CJ12STF is coming up to Ulei și filtre (20 Jan 2027).",
                "EN | 2027-01-20 | 2027-01-25 | 152500 | 150000 | CJ12STF is coming up to Ulei și filtre (25 Jan 2027 or 152,500 km).",
                "EN | 2027-01-05 |            | 152500 | 150000 | CJ12STF is coming up to Ulei și filtre (152,500 km).",
                "EN | 2027-01-05 |            | 152500 | 160000 | CJ12STF is past its Ulei și filtre (152,500 km).",
                "EN | 2027-01-05 | 2027-01-05 |        | 150000 | CJ12STF is past its Ulei și filtre (5 Jan 2027)."
            })
    void remindsOfWork(
            Language language, LocalDate dueOn, LocalDate byMonths, Integer dueKm, Integer mileageKm, String sentence) {
        var item = new DueItem(
                UUID.randomUUID(),
                UUID.randomUUID(),
                dueOn,
                byMonths,
                dueKm,
                UUID.randomUUID(),
                "Ulei și filtre",
                LocalDate.of(2026, 1, 20));

        assertThat(writer.remindOf(item, "CJ12STF", mileageKm, TODAY, shop(language)))
                .isEqualTo(sentence);
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "RO | APPOINTMENT_CONFIRMED | te așteptăm marți 19.01.2027 la 10:00 cu CJ12STF.",
                "RO | APPOINTMENT_TOMORROW  | te așteptăm mâine, 19.01.2027, la 10:00 cu CJ12STF.",
                "RO | APPOINTMENT_MOVED     | programarea pentru CJ12STF s-a mutat pe marți 19.01.2027 la 10:00.",
                "RO | APPOINTMENT_CANCELLED | programarea din 19.01.2027, ora 10:00, pentru CJ12STF este anulată.",
                "EN | APPOINTMENT_CONFIRMED | we expect you on Tuesday, 19 Jan 2027, at 10:00 with CJ12STF.",
                "EN | APPOINTMENT_TOMORROW  | we expect you tomorrow, 19 Jan 2027, at 10:00 with CJ12STF.",
                "EN | APPOINTMENT_MOVED     | the appointment for CJ12STF has moved to Tuesday, 19 Jan 2027, at 10:00.",
                "EN | APPOINTMENT_CANCELLED | the appointment on 19 Jan 2027 at 10:00 for CJ12STF is cancelled."
            })
    void tellsOfAppointments(Language language, MessageText text, String sentence) {
        assertThat(writer.tellOf(text, START, "CJ12STF", shop(language))).isEqualTo(sentence);
    }

    private static Shop shop(Language language) {
        return new Shop(UUID.randomUUID(), "Auto Popescu", language);
    }
}
