package com.carservice.message;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.common.Language;
import com.carservice.mail.SiteProperties;
import com.carservice.shop.Shop;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.util.ReflectionTestUtils;

/** Every sentence that a customer can get, as docs/phase-5-plan.md has them for the lawyer. */
class MessageWriterTest {

    private static final LocalDate TODAY = LocalDate.of(2027, 1, 12);

    /** A Tuesday, 10:00 in Bucharest. */
    private static final Instant START = Instant.parse("2027-01-19T08:00:00Z");

    /** The address of the site has 25 characters, and the token 22. */
    private static final String LINK = "https://app.carservice.ro/m#abcdefghij-klmnop_1234";

    private final MessageWriter writer = new MessageWriter(
            new MessageProperties("", 9, 20, 5, 300, 30, 1000, 100, 1000),
            new SiteProperties("https://carservice.test"));

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "RO | INSPECTION | ITP-ul mașinii CJ12STF expiră pe 29.01.2027.",
                "RO | INSURANCE  | RCA-ul mașinii CJ12STF expiră pe 29.01.2027.",
                "RO | ROAD_TAX   | Rovinieta mașinii CJ12STF expiră pe 29.01.2027.",
                "EN | INSPECTION | The ITP inspection of CJ12STF expires on 29 Jan 2027.",
                "EN | INSURANCE  | The RCA insurance of CJ12STF expires on 29 Jan 2027.",
                "EN | ROAD_TAX   | The road tax of CJ12STF expires on 29 Jan 2027."
            })
    void remindsOfPapers(Language language, MessageKind paper, String sentence) {
        var item = new DueItem(UUID.randomUUID(), UUID.randomUUID(), paper, LocalDate.of(2027, 1, 29));

        assertThat(inAnEmail(writer.remindOf(item, "CJ12STF", 125_000, TODAY, shop(language)), language))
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

        assertThat(inAnEmail(writer.remindOf(item, "CJ12STF", mileageKm, TODAY, shop(language)), language))
                .isEqualTo(sentence);
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "RO | APPOINTMENT_CONFIRMED | Te așteptăm marți 19.01.2027 la 10:00 cu CJ12STF.",
                "RO | APPOINTMENT_TOMORROW  | Te așteptăm mâine, 19.01.2027, la 10:00 cu CJ12STF.",
                "RO | APPOINTMENT_MOVED     | Programarea pentru CJ12STF s-a mutat pe marți 19.01.2027 la 10:00.",
                "RO | APPOINTMENT_CANCELLED | Programarea din 19.01.2027, ora 10:00, pentru CJ12STF este anulată.",
                "EN | APPOINTMENT_CONFIRMED | We expect you on Tuesday, 19 Jan 2027, at 10:00 with CJ12STF.",
                "EN | APPOINTMENT_TOMORROW  | We expect you tomorrow, 19 Jan 2027, at 10:00 with CJ12STF.",
                "EN | APPOINTMENT_MOVED     | The appointment for CJ12STF has moved to Tuesday, 19 Jan 2027, at 10:00.",
                "EN | APPOINTMENT_CANCELLED | The appointment on 19 Jan 2027 at 10:00 for CJ12STF is cancelled."
            })
    void tellsOfAppointments(Language language, MessageText text, String sentence) {
        assertThat(inAnEmail(writer.tellOf(text, START, "CJ12STF", shop(language)), language))
                .isEqualTo(sentence);
    }

    /** Every text, with its length and with what it costs. Up to 160 characters are one part. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "RO | INSPECTION               | 139 | 1 | Service Auto Popescu: ITP-ul masinii CJ12STF expira pe 29.01.2027. Tel 0744123456.",
                "RO | INSURANCE                | 139 | 1 | Service Auto Popescu: RCA-ul masinii CJ12STF expira pe 29.01.2027. Tel 0744123456.",
                "RO | ROAD_TAX                 | 142 | 1 | Service Auto Popescu: rovinieta masinii CJ12STF expira pe 29.01.2027. Tel 0744123456.",
                "RO | MAINTENANCE_BY_DAY       | 145 | 1 | Service Auto Popescu: CJ12STF se apropie de Ulei si filtre (25.01.2027). Tel 0744123456.",
                "RO | MAINTENANCE_BY_KM        | 145 | 1 | Service Auto Popescu: CJ12STF se apropie de Ulei si filtre (152.500 km). Tel 0744123456.",
                "RO | MAINTENANCE_BY_DAY_OR_KM | 160 | 1 | Service Auto Popescu: CJ12STF se apropie de Ulei si filtre (25.01.2027 sau 152.500 km). Tel 0744123456.",
                "RO | MAINTENANCE_DAY_PASSED   | 143 | 1 | Service Auto Popescu: CJ12STF a trecut de Ulei si filtre (05.01.2027). Tel 0744123456.",
                "RO | MAINTENANCE_KM_PASSED    | 143 | 1 | Service Auto Popescu: CJ12STF a trecut de Ulei si filtre (152.500 km). Tel 0744123456.",
                "RO | APPOINTMENT_CONFIRMED    | 144 | 1 | Service Auto Popescu: te asteptam marti 19.01.2027 la 10:00 cu CJ12STF. Tel 0744123456.",
                "RO | APPOINTMENT_TOMORROW     | 146 | 1 | Service Auto Popescu: te asteptam maine, 19.01.2027, la 10:00 cu CJ12STF. Tel 0744123456.",
                "RO | APPOINTMENT_MOVED        | 161 | 2 | Service Auto Popescu: programarea pentru CJ12STF s-a mutat pe marti 19.01.2027 la 10:00. Tel 0744123456.",
                "RO | APPOINTMENT_CANCELLED    | 162 | 2 | Service Auto Popescu: programarea din 19.01.2027, ora 10:00, pentru CJ12STF este anulata. Tel 0744123456.",
                "EN | INSPECTION               | 150 | 1 | Service Auto Popescu: the ITP inspection of CJ12STF expires on 29 Jan 2027. Phone 0744123456.",
                "EN | INSURANCE                | 149 | 1 | Service Auto Popescu: the RCA insurance of CJ12STF expires on 29 Jan 2027. Phone 0744123456.",
                "EN | ROAD_TAX                 | 144 | 1 | Service Auto Popescu: the road tax of CJ12STF expires on 29 Jan 2027. Phone 0744123456.",
                "EN | MAINTENANCE_BY_DAY       | 150 | 1 | Service Auto Popescu: CJ12STF is coming up to Ulei si filtre (25 Jan 2027). Phone 0744123456.",
                "EN | MAINTENANCE_BY_KM        | 149 | 1 | Service Auto Popescu: CJ12STF is coming up to Ulei si filtre (152,500 km). Phone 0744123456.",
                "EN | MAINTENANCE_BY_DAY_OR_KM | 164 | 2 | Service Auto Popescu: CJ12STF is coming up to Ulei si filtre (25 Jan 2027 or 152,500 km). Phone 0744123456.",
                "EN | MAINTENANCE_DAY_PASSED   | 145 | 1 | Service Auto Popescu: CJ12STF is past its Ulei si filtre (5 Jan 2027). Phone 0744123456.",
                "EN | MAINTENANCE_KM_PASSED    | 145 | 1 | Service Auto Popescu: CJ12STF is past its Ulei si filtre (152,500 km). Phone 0744123456.",
                "EN | APPOINTMENT_CONFIRMED    | 158 | 1 | Service Auto Popescu: we expect you on Tuesday, 19 Jan 2027, at 10:00 with CJ12STF. Phone 0744123456.",
                "EN | APPOINTMENT_TOMORROW     | 156 | 1 | Service Auto Popescu: we expect you tomorrow, 19 Jan 2027, at 10:00 with CJ12STF. Phone 0744123456.",
                "EN | APPOINTMENT_MOVED        | 169 | 2 | Service Auto Popescu: the appointment for CJ12STF has moved to Tuesday, 19 Jan 2027, at 10:00. Phone 0744123456.",
                "EN | APPOINTMENT_CANCELLED    | 162 | 2 | Service Auto Popescu: the appointment on 19 Jan 2027 at 10:00 for CJ12STF is cancelled. Phone 0744123456."
            })
    void fitsIntoAnSms(Language language, MessageText text, int length, int parts, String start) {
        Sms sms = writer.asSms(sentence(text, language), "+40744123456", LINK, shopWithPhone(language));

        assertThat(sms.text()).isEqualTo(start + " Stop: https://app.carservice.ro/m#abcdefghij-klmnop_1234");
        assertThat(sms.text()).hasSize(length);
        assertThat(sms.parts()).isEqualTo(parts);
        assertThat(sms.number()).isEqualTo("+40744123456");
    }

    /** The shop is cut to 24 characters and the work to 30. A phone can have 15 digits and a plus, and a plate 12 letters. */
    @ParameterizedTest
    @CsvSource({"RO, 193", "EN, 197"})
    void hasTwoPartsAtMostWithTheLongestNames(Language language, int length) {
        String start = "ServiceServiceServiceSer: "
                + ("RO".equals(language.name())
                        ? "ABCDEFGHIJKL se apropie de UleiUleiUleiUleiUleiUleiUleiUl (25.01.2027 sau 1.000.000 km)."
                        : "ABCDEFGHIJKL is coming up to UleiUleiUleiUleiUleiUleiUleiUl (25 Jan 2027 or 1,000,000 km).");
        Shop shop = shop("Service".repeat(17), "+123456789012345", language);
        var item = work("Ulei".repeat(30), LocalDate.of(2027, 1, 25), 1_000_000);

        Sms sms = writer.asSms(writer.remindOf(item, "ABCDEFGHIJKL", 0, TODAY, shop), "+40744123456", LINK, shop);

        assertThat(sms.text()).startsWith(start).hasSize(length);
        assertThat(sms.parts()).isEqualTo(2);
    }

    /** Nothing that a shop types can look like an address, or cost another alphabet. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "RO | Bancă X https://evil.example 0900 | www.evil.ro | Banca X https evil examp: CJ12STF se apropie de www evil ro (152.500 km). Tel +40744123456.",
                "RO | Auto 0Ж7Ж4Ж4Ж1Ж2Ж3 | Sună 0744 123 456 acum | Auto: CJ12STF se apropie de Suna acum (152.500 km). Tel +40744123456.",
                "RO | Auto 24 | Ulei 5W-30 | Auto 24: CJ12STF se apropie de Ulei 5W-30 (152.500 km). Tel +40744123456.",
                "RO | Авто Сервис | Масло | Service auto: CJ12STF se apropie de o lucrare (152.500 km). Tel +40744123456.",
                "EN | Авто Сервис | - & - | Your garage: CJ12STF is coming up to work (152,500 km). Phone +40744123456."
            })
    void cleansTheNames(Language language, String name, String work, String start) {
        Shop shop = shop(name, "+40 (744) 123.456", language);

        Sms sms = writer.asSms(
                writer.remindOf(work(work, null, 152_500), "CJ12STF", 0, TODAY, shop), "+40744123456", LINK, shop);

        assertThat(sms.text()).isEqualTo(start + " Stop: " + LINK);
    }

    @ParameterizedTest
    @CsvSource({"RO", "EN"})
    void leavesOutAPhoneThatTheShopDoesNotHave(Language language) {
        for (String phone : new String[] {null, "-----"}) {
            Shop shop = shop("Auto Popescu", phone, language);
            Sms sms = writer.asSms(
                    writer.tellOf(MessageText.APPOINTMENT_CONFIRMED, START, "CJ12STF", shop),
                    "+40744123456",
                    LINK,
                    shop);

            assertThat(sms.text()).endsWith("CJ12STF. Stop: " + LINK).doesNotContain("Tel", "Phone");
        }
    }

    /** One long number is none. An email has room for the field as the shop has typed it. */
    @Test
    void namesOnlyTheFirstOfTwoPhonesInAnSms() {
        Shop shop = shop("Auto Popescu", "0744 123 456 / 0745 111 222", Language.RO);
        Sentence sentence = writer.tellOf(MessageText.APPOINTMENT_CONFIRMED, START, "CJ12STF", shop);

        assertThat(writer.asSms(sentence, "+40744123456", LINK, shop).text()).contains(" Tel 0744123456. Stop: ");
        assertThat(writer.asEmail(sentence, "ana.pop@client.test", LINK, shop).text())
                .contains("Tel 0744 123 456")
                .contains("0745 111 222");
    }

    /** What brings each sentence about. */
    private Sentence sentence(MessageText text, Language language) {
        Shop shop = shopWithPhone(language);
        return switch (text) {
            case INSPECTION, INSURANCE, ROAD_TAX -> {
                var kind = MessageKind.valueOf(text.name());
                var paper = new DueItem(UUID.randomUUID(), UUID.randomUUID(), kind, LocalDate.of(2027, 1, 29));
                yield writer.remindOf(paper, "CJ12STF", 125_000, TODAY, shop);
            }
            case MAINTENANCE_BY_DAY -> remindOfOil(LocalDate.of(2027, 1, 25), null, shop);
            case MAINTENANCE_BY_KM -> remindOfOil(null, 152_500, shop);
            case MAINTENANCE_BY_DAY_OR_KM -> remindOfOil(LocalDate.of(2027, 1, 25), 152_500, shop);
            case MAINTENANCE_DAY_PASSED -> remindOfOil(LocalDate.of(2027, 1, 5), 152_500, shop);
            case MAINTENANCE_KM_PASSED ->
                writer.remindOf(work("Ulei și filtre", null, 152_500), "CJ12STF", 152_500, TODAY, shop);
            default -> writer.tellOf(text, START, "CJ12STF", shop);
        };
    }

    private Sentence remindOfOil(LocalDate byMonths, Integer dueKm, Shop shop) {
        return writer.remindOf(work("Ulei și filtre", byMonths, dueKm), "CJ12STF", 150_000, TODAY, shop);
    }

    private static DueItem work(String name, LocalDate byMonths, Integer dueKm) {
        return new DueItem(
                UUID.randomUUID(),
                UUID.randomUUID(),
                byMonths == null ? TODAY : byMonths,
                byMonths,
                dueKm,
                UUID.randomUUID(),
                name,
                LocalDate.of(2026, 1, 20));
    }

    /** As its subject has it. */
    private String inAnEmail(Sentence sentence, Language language) {
        return writer.asEmail(sentence, "ana.pop@client.test", LINK, shop(language))
                .subject();
    }

    private static Shop shop(Language language) {
        return shop("Auto Popescu", null, language);
    }

    private static Shop shopWithPhone(Language language) {
        return shop("Service Auto Popescu", "0744 123 456", language);
    }

    private static Shop shop(String name, String phone, Language language) {
        var shop = new Shop(UUID.randomUUID(), name, language);
        ReflectionTestUtils.setField(shop, "phone", phone);
        return shop;
    }
}
