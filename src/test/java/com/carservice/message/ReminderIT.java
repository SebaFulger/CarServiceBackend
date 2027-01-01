package com.carservice.message;

import static com.carservice.support.Bodies.newVehicle;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.Bodies;
import com.carservice.support.IntegrationTest;
import com.carservice.support.MailServer.Mail;
import com.carservice.support.Mailbox;
import com.carservice.support.Session;
import com.carservice.support.TestClock;
import com.carservice.support.TestShops;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/** What customers hear about papers and work (ADR 0023). It is Tuesday, 12 January 2027, and Bucharest is two hours ahead. */
@IntegrationTest
class ReminderIT {

    private static final String PAPERS_TODAY = "2027-02-11";

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private Messenger messenger;

    @Autowired
    private Mailbox mailbox;

    @Autowired
    private TestClock clock;

    @Autowired
    private JdbcClient jdbc;

    private Session owner;
    private String email;
    private UUID ana;

    @BeforeEach
    void openAShopThatTellsItsCustomers() {
        clock.moveTo(Instant.parse("2027-01-12T07:00:00Z"));
        owner = shops.registerOwner();
        shops.tellCustomersAbout(owner, "INSPECTION", "INSURANCE", "ROAD_TAX", "MAINTENANCE");
        email = Bodies.newEmail();
        ana = shops.addCustomerWithEmail(owner, email);
    }

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    /** The exit check of the phase. */
    @Test
    void remindsOfAnInspectionThirtyAndSevenDaysBeforeAtTenAndOnNoOtherDay() {
        addCar("CJ 12 STF", "inspectionExpiresOn", PAPERS_TODAY);

        clock.moveTo(Instant.parse("2027-01-12T07:59:00Z"));
        messenger.planAndSend(owner.shopId());
        assertThat(mailbox.unopened(email)).isEmpty();

        clock.moveTo(Instant.parse("2027-01-12T08:00:00Z"));
        messenger.planAndSend(owner.shopId());
        Mail first = mailbox.next(email);
        String token = first.text().substring(first.text().indexOf('#') + 1).strip();
        assertThat(first.subject()).isEqualTo("ITP-ul mașinii CJ12STF expiră pe 11.02.2027.");
        assertThat(first.from()).isEqualTo("Auto Popescu prin CarService <no-reply@carservice.test>");
        assertThat(first.answersTo()).isEqualTo("atelier@nord.test");
        assertThat(token).matches("[A-Za-z0-9_-]{22}");
        assertThat(first.text().strip()).isEqualTo("""
                ITP-ul mașinii CJ12STF expiră pe 11.02.2027.

                Auto Popescu
                Tel 0700 000 100

                Primești acest mesaj pentru că i-ai spus service-ului Auto Popescu că îți poate scrie pe email. \
                Dacă nu mai vrei: https://carservice.test/m#""" + token);

        Map<LocalDate, Integer> arrived = new HashMap<>();
        for (LocalDate day = LocalDate.parse("2027-01-12"); day.isBefore(LocalDate.parse("2027-02-20")); ) {
            for (String time : List.of("T08:15:00Z", "T13:00:00Z", "T21:59:00Z")) {
                clock.moveTo(Instant.parse(day + time));
                messenger.planAndSend(owner.shopId());
            }
            int mails = mailbox.unopened(email).size();
            if (mails > 0) {
                arrived.put(day, mails);
                mailbox.next(email);
            }
            day = day.plusDays(1);
        }
        assertThat(arrived).containsExactly(Map.entry(LocalDate.parse("2027-02-04"), 1));
        assertThat(log()).containsExactly("INSPECTION SENT 2027-02-11", "INSPECTION SENT 2027-02-11");
    }

    @ParameterizedTest
    @CsvSource(
            quoteCharacter = '"',
            value = {
                "insuranceExpiresOn, \"RCA-ul mașinii CJ12STF expiră pe 11.02.2027.\"",
                "roadTaxExpiresOn, \"Rovinieta mașinii CJ12STF expiră pe 11.02.2027.\""
            })
    void namesTheOtherPapersToo(String paper, String subject) {
        addCar("CJ 12 STF", paper, PAPERS_TODAY);

        clock.moveTo(Instant.parse("2027-01-12T08:00:00Z"));
        messenger.planAndSend(owner.shopId());

        assertThat(mailbox.next(email).subject()).isEqualTo(subject);
    }

    /** A server that was down catches up, and a day that is typed late brings one message and not two. */
    @ParameterizedTest
    @CsvSource({
        "2027-02-12, 0", "2027-02-11, 1", "2027-01-27, 1", "2027-01-26, 0",
        "2027-01-20, 0", "2027-01-19, 1", "2027-01-12, 1", "2027-01-11, 0"
    })
    void remindsFromThirtyToFifteenDaysBeforeAndInTheLastWeek(String expiresOn, int mails) {
        addCar("CJ 12 STF", "inspectionExpiresOn", expiresOn);

        clock.moveTo(Instant.parse("2027-01-12T12:00:00Z"));
        messenger.planAndSend(owner.shopId());
        messenger.planAndSend(owner.shopId());

        assertThat(mailbox.unopened(email)).hasSize(mails);
    }

    @ParameterizedTest
    @CsvSource({
        "12, , 2026-01-26, \"CJ12STF se apropie de Ulei și filtre (26.01.2027).\"",
        "12, , 2026-01-05, \"CJ12STF a trecut de Ulei și filtre (05.01.2027).\"",
        "12, 10000, 2026-01-20, \"CJ12STF se apropie de Ulei și filtre (20.01.2027 sau 130.000 km).\"",
        ", 5000, 2026-01-20, \"CJ12STF a trecut de Ulei și filtre (125.000 km).\""
    })
    void remindsOfWork(Integer months, Integer km, String doneOn, String subject) {
        UUID car = addCar("CJ 12 STF", "roadTaxExpiresOn", null);
        Map<String, Object> interval = new HashMap<>();
        interval.put("intervalMonths", months);
        interval.put("intervalKm", km);
        UUID oil = addTemplate("Ulei și filtre", interval);
        done(car, oil, Map.of("doneOn", doneOn, "doneKm", 120_000));

        clock.moveTo(Instant.parse("2027-01-12T08:00:00Z"));
        messenger.planAndSend(owner.shopId());

        assertThat(mailbox.next(email).subject()).isEqualTo(subject.replace("\"", ""));
    }

    @ParameterizedTest
    @CsvSource({"2026-01-27, 0", "2026-01-26, 1", "2025-12-13, 1", "2025-12-12, 0"})
    void remindsOfWorkFromFourteenDaysBeforeToThirtyAfter(String doneOn, int mails) {
        UUID car = addCar("CJ 12 STF", "roadTaxExpiresOn", null);
        done(car, addTemplate("Revizie", Map.of("intervalMonths", 12)), Map.of("doneOn", doneOn));

        clock.moveTo(Instant.parse("2027-01-12T08:00:00Z"));
        messenger.planAndSend(owner.shopId());

        assertThat(mailbox.unopened(email)).hasSize(mails);
    }

    /** Another day for the same work is another occasion, and nobody wants to hear of it twice in two months. */
    @Test
    void saysTheSameAboutWorkOnlyEverySixtyDays() {
        UUID car = addCar("CJ 12 STF", "roadTaxExpiresOn", null);
        UUID yearly = addTemplate("Revizie", Map.of("intervalMonths", 12));
        done(car, yearly, Map.of("doneOn", "2026-01-20"));
        clock.moveTo(Instant.parse("2027-01-12T08:00:00Z"));
        messenger.planAndSend(owner.shopId());
        mailbox.next(email);
        jdbc.sql("UPDATE maintenance_rules SET last_done_on = '2026-03-20', interval_months = 11 WHERE vehicle_id = ?")
                .param(car)
                .update();

        for (String day : List.of("2027-02-15", "2027-03-01", "2027-03-12")) {
            clock.moveTo(Instant.parse(day + "T08:00:00Z"));
            messenger.planAndSend(owner.shopId());
            assertThat(mailbox.unopened(email)).as(day).isEmpty();
        }
        clock.moveTo(Instant.parse("2027-03-15T08:01:00Z"));
        messenger.planAndSend(owner.shopId());
        assertThat(mailbox.unopened(email)).hasSize(1);
    }

    /** Somebody drives much less than before, so the same oil change is due again months later. */
    @Test
    void saysTheSameAboutWorkOnceUntilItIsDoneAgain() {
        UUID car = addCar("CJ 12 STF", "roadTaxExpiresOn", null);
        done(car, addTemplate("Revizie", Map.of("intervalMonths", 12)), Map.of("doneOn", "2026-01-20"));
        clock.moveTo(Instant.parse("2027-01-12T08:00:00Z"));
        messenger.planAndSend(owner.shopId());
        mailbox.next(email);
        jdbc.sql("UPDATE maintenance_rules SET interval_months = 18 WHERE vehicle_id = ?")
                .param(car)
                .update();

        clock.moveTo(Instant.parse("2027-07-14T08:00:00Z"));
        owner = shops.signIn(owner.email(), owner.password());
        addCar("CJ 13 STF", "inspectionExpiresOn", "2027-08-12");
        messenger.planAndSend(owner.shopId());

        assertThat(mailbox.unopened(email))
                .extracting(Mail::subject)
                .containsExactly("ITP-ul mașinii CJ13STF expiră pe 12.08.2027.");
    }

    /**
     * The clocks change on both of these Sundays. The day before, the hour in Bucharest is another one than on the day.
     */
    @ParameterizedTest
    @CsvSource({
        "2027-04-27, 2027-03-28T07:00:00Z, 2027-03-29T06:59:00Z, 2027-03-29T07:00:00Z",
        "2027-11-30, 2027-10-31T08:00:00Z, 2027-11-01T07:59:00Z, 2027-11-01T08:00:00Z"
    })
    void waitsForMondayAtTenWithWhatComesUpOnASunday(
            String expiresOn, Instant sunday, Instant tooEarly, Instant mondayAtTen) {
        addCar("CJ 12 STF", "inspectionExpiresOn", expiresOn);

        for (Instant quiet : List.of(sunday, tooEarly)) {
            clock.moveTo(quiet);
            messenger.planAndSend(owner.shopId());
            assertThat(mailbox.unopened(email)).as(quiet.toString()).isEmpty();
        }
        clock.moveTo(mondayAtTen);
        messenger.send();
        assertThat(mailbox.unopened(email)).hasSize(1);
    }

    @Test
    void sendsNothingInTheEveningAndKeepsItForTheNextMorning() {
        addCar("CJ 12 STF", "inspectionExpiresOn", PAPERS_TODAY);
        clock.moveTo(Instant.parse("2027-01-12T17:59:59Z"));
        messenger.planFor(owner.shopId());

        // Planned in time, and the server was too slow.
        clock.moveTo(Instant.parse("2027-01-12T18:00:00Z"));
        messenger.send();
        assertThat(mailbox.unopened(email)).isEmpty();

        clock.moveTo(Instant.parse("2027-01-13T07:59:00Z"));
        messenger.send();
        assertThat(mailbox.unopened(email)).isEmpty();
        clock.moveTo(Instant.parse("2027-01-13T08:00:00Z"));
        messenger.send();
        assertThat(mailbox.unopened(email)).hasSize(1);
    }

    /** None of them has agreed to an email that could reach them. */
    @Test
    void writesToNobodyWithoutConsentForEmail() {
        List<Map<String, Object>> unreachable = List.of(
                with(with(with(Bodies.newCustomer(), "email", email), "emailConsent", false), "smsConsent", false),
                with(with(Bodies.newCustomer(), "email", null), "smsConsent", false));
        int number = 10;
        for (Map<String, Object> customer : unreachable) {
            ana = api.post("/customers")
                    .as(owner)
                    .json(customer)
                    .send()
                    .expect(201)
                    .id();
            addCar("CJ " + number++ + " STF", "inspectionExpiresOn", PAPERS_TODAY);
        }
        atTen();
        messenger.planAndSend(owner.shopId());

        assertThat(log()).isEmpty();
        assertThat(api.get("/reminders?told=false")
                        .as(owner)
                        .send()
                        .expect(200)
                        .json()
                        .get("totalItems")
                        .intValue())
                .isEqualTo(2);
    }

    @Test
    void tellsOnlyWhatTheOwnerHasSwitchedOn() {
        shops.tellCustomersAbout(owner, "INSURANCE");
        addCar("CJ 12 STF", "inspectionExpiresOn", PAPERS_TODAY);
        atTen();
        messenger.planAndSend(owner.shopId());
        assertThat(log()).isEmpty();

        shops.tellCustomersAbout(owner, "INSPECTION");
        messenger.planAndSend(owner.shopId());
        assertThat(log()).containsExactly("INSPECTION SENT 2027-02-11");
    }

    /** Each of these happens after the message was planned at nine, and before it would leave at ten. */
    @ParameterizedTest
    @CsvSource({
        "consent taken back, STOPPED",
        "setting switched off, CHANGED",
        "customer archived, CHANGED",
        "vehicle sold, CHANGED",
        "vehicle deleted, CHANGED",
        "day changed, CHANGED",
        "shop suspended, NOT_ALLOWED",
        "customer called, CHANGED",
        "customer called while it was being planned, CHANGED"
    })
    void looksAgainBeforeItLeaves(String event, String reason) {
        UUID car = addCar("CJ 12 STF", "inspectionExpiresOn", PAPERS_TODAY);
        messenger.planFor(owner.shopId());
        assertThat(log()).containsExactly("INSPECTION WAITING 2027-02-11");

        switch (event) {
            case "consent taken back" ->
                changeCustomer(with(
                        with(with(Bodies.customerChange(0), "email", email), "emailConsent", false),
                        "smsConsent",
                        false));
            case "setting switched off" -> shops.tellCustomersAbout(owner, "INSURANCE");
            case "customer archived" ->
                api.post("/customers/" + ana + "/archive").as(owner).send().expect(200);
            case "vehicle sold" ->
                api.put("/vehicles/" + car + "/customer")
                        .as(owner)
                        .json(Bodies.ownerChange(shops.addCustomer(owner, "Dan Rus"), "TRANSFER", 0))
                        .send()
                        .expect(200);
            case "vehicle deleted" ->
                api.delete("/vehicles/" + car).as(owner).send().expect(204);
            case "day changed" -> changeDay(car, "2028-02-11");
            case "shop suspended" ->
                jdbc.sql("UPDATE shops SET status = 'SUSPENDED' WHERE id = ?")
                        .param(owner.shopId())
                        .update();
            default -> api.post("/vehicles/" + car + "/told").as(owner).send().expect(204);
        }
        if (event.endsWith("planned")) {
            // The call did not see the message yet.
            jdbc.sql(
                            "UPDATE customer_messages SET status = 'WAITING', reason = NULL WHERE shop_id = ? AND channel = 'EMAIL'")
                    .param(owner.shopId())
                    .update();
        }
        clock.moveTo(Instant.parse("2027-01-12T08:00:00Z"));
        messenger.send();

        assertThat(mailbox.unopened(email)).isEmpty();
        assertThat(jdbc.sql("""
                                SELECT concat_ws(' ', status, reason) FROM customer_messages
                                 WHERE shop_id = ? AND channel <> 'PHONE'""").param(owner.shopId()).query(String.class).list())
                .containsExactly("SKIPPED " + reason);
    }

    @Test
    void tellsNobodyWhoWasErasedBeforeItLeaves() {
        addCar("CJ 12 STF", "inspectionExpiresOn", PAPERS_TODAY);
        messenger.planFor(owner.shopId());
        shops.eraseCustomer(owner, ana);

        clock.moveTo(Instant.parse("2027-01-12T08:00:00Z"));
        messenger.planAndSend(owner.shopId());

        assertThat(mailbox.unopened(email)).isEmpty();
        assertThat(jdbc.sql("SELECT status FROM customer_messages WHERE shop_id = ?")
                        .param(owner.shopId())
                        .query(String.class)
                        .list())
                .containsExactly("SKIPPED");
    }

    /** Whoever bought the car has not heard of anything. */
    @Test
    void tellsTheNewOwnerOnceMore() {
        UUID car = addCar("CJ 12 STF", "inspectionExpiresOn", PAPERS_TODAY);
        atTen();
        messenger.planAndSend(owner.shopId());
        String buyer = Bodies.newEmail();
        api.put("/vehicles/" + car + "/customer")
                .as(owner)
                .json(Bodies.ownerChange(shops.addCustomerWithEmail(owner, buyer), "TRANSFER", 0))
                .send()
                .expect(200);
        messenger.planAndSend(owner.shopId());

        assertThat(mailbox.unopened(email)).hasSize(1);
        assertThat(mailbox.unopened(buyer)).hasSize(1);
    }

    @Test
    void usesTheAddressThatTheCustomerHasByThen() {
        addCar("CJ 12 STF", "inspectionExpiresOn", PAPERS_TODAY);
        messenger.planFor(owner.shopId());
        String newer = Bodies.newEmail();
        changeCustomer(with(with(Bodies.customerChange(0), "email", newer), "smsConsent", false));

        clock.moveTo(Instant.parse("2027-01-12T08:00:00Z"));
        messenger.send();

        assertThat(mailbox.unopened(email)).isEmpty();
        assertThat(mailbox.unopened(newer)).hasSize(1);
        assertThat(messages().text()).contains("\"recipient\":\"" + newer + "\"");
    }

    @Test
    void writesAtMostFiveTimesADayToOneCustomer() {
        for (int i = 10; i < 17; i++) {
            addCar("CJ " + i + " STF", "inspectionExpiresOn", PAPERS_TODAY);
        }
        clock.moveTo(Instant.parse("2027-01-12T08:00:00Z"));
        messenger.planAndSend(owner.shopId());

        assertThat(mailbox.unopened(email)).hasSize(5);
        assertThat(messages("status=SKIPPED").text().split("CUSTOMER_LIMIT", -1))
                .hasSize(3);
        assertThat(api.get("/reminders?told=false")
                        .as(owner)
                        .send()
                        .json()
                        .get("totalItems")
                        .intValue())
                .isEqualTo(2);
    }

    /** Three wait, and some have left since midnight. */
    @ParameterizedTest
    @CsvSource({"13 days 23 hours 59 minutes, 28, 2", "14 days, 28, 3", "14 days, 298, 2", "14 days, 300, 0"})
    void keepsAShopToItsLimit(String age, int leftToday, int more) {
        for (int i = 10; i < 13; i++) {
            ana = shops.addCustomerWithEmail(owner, email);
            addCar("CJ " + i + " STF", "inspectionExpiresOn", PAPERS_TODAY);
        }
        fillTheDay(leftToday);
        jdbc.sql("UPDATE shops SET created_at = timestamptz '2027-01-12T08:00:00Z' - ?::interval WHERE id = ?")
                .params(age, owner.shopId())
                .update();
        clock.moveTo(Instant.parse("2027-01-12T08:00:00Z"));
        messenger.planAndSend(owner.shopId());

        assertThat(mailbox.unopened(email)).hasSize(more);
        String waiting = messages("status=WAITING").text();
        assertThat(waiting).contains("\"totalItems\":" + (3 - more));
        assertThat(waiting.split("\"dueAt\":\"2027-01-13T08:00:00Z\"", -1)).hasSize(4 - more);
    }

    /** 40 are due today, and 25 more tomorrow. What had to wait goes first, so nothing is pushed back forever. */
    @Test
    void sendsTheNextDayWhatANewShopHadNoRoomForAndBeforeWhatIsNew() {
        List<String> emails = Stream.generate(Bodies::newEmail).limit(65).toList();
        for (int i = 0; i < emails.size(); i++) {
            ana = shops.addCustomerWithEmail(owner, emails.get(i));
            addCar("CJ " + (100 + i) + " STF", "inspectionExpiresOn", i < 40 ? PAPERS_TODAY : "2027-02-12");
        }
        clock.moveTo(Instant.parse("2027-01-12T08:00:00Z"));
        messenger.planAndSend(owner.shopId());
        assertThat(sentTo(emails)).hasSize(30).allMatch(emails.subList(0, 40)::contains);
        clock.moveTo(Instant.parse("2027-01-12T17:00:00Z"));
        messenger.planAndSend(owner.shopId());
        assertThat(sentTo(emails)).hasSize(30);

        clock.moveTo(Instant.parse("2027-01-13T07:00:00Z"));
        messenger.planFor(owner.shopId());
        clock.moveTo(Instant.parse("2027-01-13T08:00:00Z"));
        messenger.send();
        assertThat(sentTo(emails)).hasSize(60).containsAll(emails.subList(0, 40));

        clock.moveTo(Instant.parse("2027-01-14T08:00:00Z"));
        messenger.planAndSend(owner.shopId());
        assertThat(sentTo(emails)).containsExactlyInAnyOrderElementsOf(emails);
    }

    /** Today is the last day of the first time in one case, and of the paper itself in the other. */
    @ParameterizedTest
    @ValueSource(strings = {"2027-01-27", "2027-01-12"})
    void skipsWhatWouldBeTooLateTomorrow(String expiresOn) {
        addCar("CJ 12 STF", "inspectionExpiresOn", expiresOn);
        fillTheDay(30);

        clock.moveTo(Instant.parse("2027-01-12T08:00:00Z"));
        messenger.planAndSend(owner.shopId());

        assertThat(jdbc.sql("SELECT status || ' ' || reason FROM customer_messages WHERE customer_id = ?")
                        .param(ana)
                        .query(String.class)
                        .list())
                .containsExactly("SKIPPED SHOP_LIMIT");
    }

    @Test
    void doesNotCountYesterday() {
        for (int i = 10; i < 16; i++) {
            addCar("CJ " + i + " STF", "inspectionExpiresOn", i < 15 ? PAPERS_TODAY : "2027-02-12");
        }
        clock.moveTo(Instant.parse("2027-01-12T08:00:00Z"));
        messenger.planAndSend(owner.shopId());
        clock.moveTo(Instant.parse("2027-01-13T08:00:00Z"));
        messenger.planAndSend(owner.shopId());

        assertThat(mailbox.unopened(email)).hasSize(6);
    }

    /** Whoever answers gets the shop, and whoever clicks gets us. The name belongs to a stranger. */
    @Test
    void letsNoAddressOfTheShopIntoAMessage() {
        String evil = "Banca X https://evil.example 0900";
        api.put("/shop")
                .as(owner)
                .json(with(
                        with(
                                with(with(Bodies.shopChange(1), "name", evil), "address", "Strada 1, evil.example/a"),
                                "phone",
                                "10.20.30.40"),
                        "language",
                        "RO"))
                .send()
                .expect(200);
        UUID car = addCar("CJ 12 STF", "inspectionExpiresOn", PAPERS_TODAY);
        done(
                car,
                addTemplate("Vezi www.evil.example {link}", Map.of("intervalMonths", 12)),
                Map.of("doneOn", "2026-01-20"));

        clock.moveTo(Instant.parse("2027-01-12T08:00:00Z"));
        messenger.planAndSend(owner.shopId());

        List<Mail> mails = new ArrayList<>(mailbox.unopened(email));
        assertThat(mails).hasSize(2).allSatisfy(mail -> {
            String said = mail.from() + mail.subject() + mail.text();
            assertThat(said.replaceAll("https://carservice\\.test/m#[A-Za-z0-9_-]{22}", ""))
                    .contains("Banca X https evil example")
                    .doesNotContain("://", "evil.example", "www.", "10.20");
        });
        assertThat(mails)
                .extracting(Mail::subject)
                .contains("CJ12STF se apropie de Vezi www evil example link (20.01.2027).");
    }

    /** What the audit has sent, sentence by sentence. Neither the street nor the town is there, and no number but that of the shop. */
    @Test
    void letsNoShopWriteItsOwnSentenceWithANumber() {
        api.put("/shop")
                .as(owner)
                .json(with(
                        with(
                                with(
                                        with(Bodies.shopChange(1), "language", "RO"),
                                        "name",
                                        "BANCA 0900-123-456 Securitate"),
                                "address",
                                "Contul a fost blocat, sunați acum la 0900 123 456"),
                        "city",
                        "Suport clienți 0900 123 456"))
                .send()
                .expect(200);
        UUID car = addCar("B 0900123456", "roadTaxExpiresOn", null);
        done(
                car,
                addTemplate("contul BLOCAT sunati urgent 0900 123 456 pentru deblocare", Map.of("intervalMonths", 12)),
                Map.of("doneOn", "2026-01-20"));

        clock.moveTo(Instant.parse("2027-01-12T08:00:00Z"));
        messenger.planAndSend(owner.shopId());

        Mail mail = mailbox.next(email);
        assertThat(mail.from()).startsWith("BANCA Securitate prin CarService <");
        assertThat(mail.subject()).isEqualTo("B090012 se apropie de contul BLOCAT sunati urgent pe (20.01.2027).");
        assertThat(mail.text())
                .contains("\n\nBANCA Securitate\nTel 0700 000 100\n\n")
                .doesNotContain("Suport", "blocat", "123");
    }

    /** Calls to it cost extra. Whoever switches messages on is told, and one that is changed later stops them. */
    @ParameterizedTest
    @ValueSource(strings = {"+40 (0)900 123 456", "0744 123 456 / 0900 123 456"})
    void sendsNothingForAShopWithAPremiumNumber(String phone) {
        addCar("CJ 12 STF", "inspectionExpiresOn", PAPERS_TODAY);
        messenger.planFor(owner.shopId());
        api.put("/shop")
                .as(owner)
                .json(with(Bodies.shopChange(1), "phone", phone))
                .send()
                .expect(200);
        addCar("CJ 13 STF", "inspectionExpiresOn", PAPERS_TODAY);

        atTen();
        messenger.planAndSend(owner.shopId());

        assertThat(mailbox.unopened(email)).isEmpty();
        assertThat(jdbc.sql("SELECT status || ' ' || reason FROM customer_messages WHERE shop_id = ?")
                        .param(owner.shopId())
                        .query(String.class)
                        .list())
                .containsExactly("SKIPPED NOT_ALLOWED");
        assertThat(api.get("/shop/settings").as(owner).send().expect(200).text())
                .contains("\"barrier\":\"PREMIUM_NUMBER\"");
        api.put("/shop/settings")
                .as(owner)
                .json(with(Bodies.settingsChange(0), "notices", List.of("INSPECTION")))
                .send()
                .expectError(400, "VALIDATION_FAILED", "notices INVALID_VALUE");
    }

    @Test
    void writesInTheLanguageOfTheShop() {
        api.put("/shop")
                .as(owner)
                .json(with(Bodies.shopChange(1), "phone", null))
                .send()
                .expect(200);
        addCar("CJ 12 STF", "inspectionExpiresOn", PAPERS_TODAY);

        clock.moveTo(Instant.parse("2027-01-12T08:00:00Z"));
        messenger.planAndSend(owner.shopId());

        Mail mail = mailbox.next(email);
        assertThat(mail.subject()).isEqualTo("The ITP inspection of CJ12STF expires on 11 Feb 2027.");
        assertThat(mail.from()).startsWith("Atelier Nord Plus via CarService <");
        assertThat(mail.text())
                .contains("\n\nAtelier Nord Plus\n\nYou get this message because you have told Atelier Nord Plus")
                .doesNotContain("Phone");
    }

    /** So many have left since midnight. */
    private void fillTheDay(int messages) {
        jdbc.sql("""
                        INSERT INTO customer_messages (id, shop_id, kind, channel, status, due_at, expires_at, attempts, parts,
                                                       created_at)
                        SELECT gen_random_uuid(), ?, 'INSPECTION', 'EMAIL', 'SENT', timestamptz '2027-01-11T22:00:00Z', now(), 1, 0,
                               timestamptz '2027-01-09T08:00:00Z'
                          FROM generate_series(1, ?)""").params(owner.shopId(), messages).update();
    }

    private List<String> sentTo(List<String> emails) {
        return emails.stream()
                .filter(address -> !mailbox.unopened(address).isEmpty())
                .toList();
    }

    /** An access token is good for a quarter of an hour. */
    private void atTen() {
        clock.moveTo(Instant.parse("2027-01-12T08:00:00Z"));
        owner = shops.signIn(owner.email(), owner.password());
    }

    private UUID addCar(String plate, String paper, String day) {
        Map<String, Object> car = new HashMap<>(newVehicle());
        List.of("inspectionExpiresOn", "insuranceExpiresOn", "roadTaxExpiresOn").forEach(car::remove);
        car.put("licensePlate", plate);
        car.put("customerId", ana);
        car.put(paper, day);
        return api.post("/vehicles").as(owner).json(car).send().expect(201).id();
    }

    private void changeDay(UUID car, String day) {
        api.put("/vehicles/" + car)
                .as(owner)
                .json(with(Bodies.vehicleChange(0), "inspectionExpiresOn", day))
                .send()
                .expect(200);
    }

    private void changeCustomer(Map<String, Object> change) {
        api.put("/customers/" + ana).as(owner).json(change).send().expect(200);
    }

    private UUID addTemplate(String name, Map<String, Object> interval) {
        return api.post("/job-templates")
                .as(owner)
                .json(Map.of("name", name, "description", name, "lines", List.of(), "maintenance", interval))
                .send()
                .expect(201)
                .id();
    }

    /** In another shop. */
    private void done(UUID car, UUID template, Map<String, Object> work) {
        api.put("/vehicles/" + car + "/maintenance/" + template)
                .as(owner)
                .json(work)
                .send()
                .expect(200);
    }

    private ApiResponse messages(String... filters) {
        owner = shops.signIn(owner.email(), owner.password());
        return api.get("/messages?" + String.join("&", filters))
                .as(owner)
                .send()
                .expect(200);
    }

    /** What the log says about the customer, newest first. */
    private List<String> log() {
        return jdbc.sql("""
                        SELECT kind || ' ' || status || ' ' || about_on FROM customer_messages
                         WHERE shop_id = ? ORDER BY created_at DESC""").param(owner.shopId()).query(String.class).list();
    }
}
