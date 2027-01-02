package com.carservice.message;

import static com.carservice.support.Bodies.newVehicle;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.carservice.common.time.SqlTime;
import com.carservice.feature.FeatureSwitches;
import com.carservice.mail.Mailer;
import com.carservice.mail.Mailers;
import com.carservice.shop.ShopRepository;
import com.carservice.sms.SmsGateway;
import com.carservice.support.ApiClient;
import com.carservice.support.Bodies;
import com.carservice.support.IntegrationTest;
import com.carservice.support.MailServer;
import com.carservice.support.Mailbox;
import com.carservice.support.Session;
import com.carservice.support.SharedPostgres;
import com.carservice.support.SilentServer;
import com.carservice.support.SmsServer;
import com.carservice.support.TestClock;
import com.carservice.support.TestShops;
import com.carservice.tenancy.TenantScope;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/** Which way a message goes, once at most, and what it may cost (ADR 0025). It is Tuesday, 12 January 2027, 10:00. */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class SmsDeliveryIT {

    private static final String NO_MONEY = "{\"error\":103,\"message\":\"Insufficient credits\"}";
    private static final String BLOCKED = "{\"error\":57,\"message\":\"The number is blacklisted\"}";

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private Messenger messenger;

    @Autowired
    private MessageJob job;

    @Autowired
    private MessagePlanner planner;

    @Autowired
    private MessageQueue queue;

    @Autowired
    private MessageOutbox outbox;

    @Autowired
    private MessageNumbers numbers;

    @Autowired
    private MeterRegistry metrics;

    @Autowired
    private SmsGateway sms;

    @Autowired
    private Mailer mailer;

    @Autowired
    private ShopRepository shopRows;

    @Autowired
    private TransactionTemplate transaction;

    @Autowired
    private SmsServer provider;

    @Autowired
    private MailServer mailServer;

    @Autowired
    private Mailbox mailbox;

    @Autowired
    private FeatureSwitches switches;

    @Autowired
    private TestClock clock;

    @Autowired
    private JdbcClient jdbc;

    private Session owner;
    private String email;
    private String phone;

    @BeforeEach
    void openAShop() {
        clock.moveTo(Instant.parse("2027-01-12T08:00:00Z"));
        // What other tests have left behind. The SMS of all shops count together.
        jdbc.sql("DELETE FROM customer_messages WHERE status = 'WAITING' OR channel = 'SMS'")
                .update();
        owner = shops.registerOwner();
        shops.tellCustomersAbout(owner, "INSPECTION", "APPOINTMENT");
        openSince("2026-11-01T08:00:00Z");
        email = Bodies.newEmail();
        phone = Bodies.newPhone();
    }

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @Test
    void sendsAnSmsThatStopsWithItsLink() {
        UUID ana = addCustomer("SMS", true, true);
        addCar("CJ 12 STF", ana);

        messenger.planAndSend(owner.shopId());

        String text = provider.receivedFor("4" + phone).getFirst().text();
        String token = text.substring(text.indexOf('#') + 1);
        assertThat(text)
                .isEqualTo("Auto Popescu: ITP-ul masinii CJ12STF expira pe 11.02.2027. Tel 0700000100."
                        + " Stop: https://carservice.test/m#" + token);
        assertThat(token).matches("[A-Za-z0-9_-]{22}");
        assertThat(mailbox.unopened(email)).isEmpty();
        assertThat(states()).containsExactly("SMS SENT +4" + phone + " 1 1");
        assertThat(usage()).isEqualTo("{\"available\":true,\"used\":1,\"limit\":100,\"countedUntil\":\"2027-02-01\"}");
        JsonNode shown = messages("").getFirst();
        assertThat(shown.get("channel").stringValue()).isEqualTo("SMS");
        assertThat(shown.get("recipient").stringValue()).isEqualTo("+4" + phone);

        api.post("/messages/link/stop").json(Bodies.link(token)).send().expect(204);
        clock.moveTo(Instant.parse("2027-02-04T08:00:00Z"));
        messenger.planAndSend(owner.shopId());
        assertThat(provider.receivedFor("4" + phone)).hasSize(1);
        assertThat(mailbox.unopened(email)).isEmpty();
    }

    /** The first is shown while it waits, and then comes what has become of it. */
    @ParameterizedTest
    @CsvSource(
            nullValues = "-",
            value = {
                // Both ways are open
                "SMS, true, true, mobile, true, SMS, SMS SENT",
                "EMAIL, true, true, mobile, true, EMAIL, EMAIL SENT",
                "PHONE, true, true, mobile, true, EMAIL, EMAIL SENT",
                "-, true, true, mobile, true, EMAIL, EMAIL SENT",
                // Only one of them
                "EMAIL, true, false, mobile, true, SMS, SMS SENT",
                "SMS, false, true, mobile, true, EMAIL, EMAIL SENT",
                "EMAIL, true, true, mobile, false, SMS, SMS SENT",
                "SMS, true, true, -, true, EMAIL, EMAIL SENT",
                "SMS, true, true, 0264 123 456, true, EMAIL, EMAIL SENT",
                "SMS, true, true, +49 171 1234567, true, EMAIL, EMAIL SENT",
                // A number that gets no SMS, and nothing else
                "SMS, true, false, 0264 123 456, true, SMS, SMS FAILED ADDRESS_REFUSED 0264 123 456 0 0",
                "EMAIL, true, false, +49 171 1234567, true, SMS, SMS FAILED ADDRESS_REFUSED +49 171 1234567 0 0",
                "EMAIL, true, true, 0264 123 456, false, SMS, SMS FAILED ADDRESS_REFUSED 0264 123 456 0 0",
                // Nobody to write to
                "SMS, true, false, -, true, -, -",
                "SMS, false, false, mobile, true, -, -",
                "SMS, false, true, mobile, false, -, -"
            })
    void choosesTheWay(
            String preferred,
            boolean smsConsent,
            boolean emailConsent,
            String typed,
            boolean hasEmail,
            String expected,
            String outcome) {
        phone = "mobile".equals(typed) ? phone : typed;
        email = hasEmail ? email : null;
        UUID ana = addCustomer(preferred, smsConsent, emailConsent);
        addCar("CJ 12 STF", ana);

        int asked = provider.received().size();
        messenger.planFor(owner.shopId());
        assertThat(messages("?status=WAITING"))
                .extracting(each -> each.get("channel").stringValue())
                .containsExactlyElementsOf(expected == null ? List.of() : List.of(expected));
        messenger.send();

        if (outcome == null) {
            assertThat(states()).isEmpty();
        } else {
            assertThat(states()).singleElement().asString().startsWith(outcome);
        }
        assertThat(provider.received()).hasSize(asked + ("SMS SENT".equals(outcome) ? 1 : 0));
        assertThat(email == null ? List.of() : mailbox.unopened(email)).hasSize("EMAIL SENT".equals(outcome) ? 1 : 0);
    }

    /** Between planning and sending somebody has changed their mind. */
    @Test
    void goesTheWayThatIsOpenWhenItLeaves() {
        UUID ana = addCustomer("SMS", true, true);
        addCar("CJ 12 STF", ana);
        messenger.planFor(owner.shopId());
        api.put("/customers/" + ana)
                .as(owner)
                .json(with(customer("SMS", false, true), "version", 0))
                .send()
                .expect(200);

        messenger.send();

        assertThat(provider.receivedFor("4" + phone)).isEmpty();
        assertThat(mailbox.unopened(email)).hasSize(1);
        assertThat(states()).containsExactly("EMAIL SENT " + email + " 1 0");
    }

    /** This message has failed. The next one takes the other way, and nobody is asked about the number again. */
    @Test
    void doesNotTakeTheOtherWayAfterANoForGood() {
        addCar("CJ 12 STF", addCustomer("SMS", true, true));
        provider.reactTo("4" + phone, SmsServer.answering(200, BLOCKED));
        messenger.planAndSend(owner.shopId());
        messenger.planAndSend(owner.shopId());

        assertThat(states()).containsExactly("SMS FAILED ADDRESS_REFUSED +4" + phone + " 1 0");
        assertThat(mailbox.unopened(email)).isEmpty();
        assertThat(usage()).contains("\"used\":0");
        provider.takeAgain("4" + phone);

        clock.moveTo(Instant.parse("2027-02-04T08:00:00Z"));
        messenger.planAndSend(owner.shopId());

        assertThat(mailbox.unopened(email)).hasSize(1);
        assertThat(provider.receivedFor("4" + phone)).hasSize(1);
    }

    @Test
    void asksNobodyAboutANumberThatWasRefusedBefore() {
        UUID ana = addCustomer("SMS", true, false);
        addCar("CJ 12 STF", ana);
        provider.reactTo("4" + phone, SmsServer.answering(200, BLOCKED));
        messenger.planAndSend(owner.shopId());
        provider.takeAgain("4" + phone);
        clock.moveTo(Instant.parse("2027-02-04T08:00:00Z"));
        messenger.planAndSend(owner.shopId());

        assertThat(states())
                .containsExactlyInAnyOrder(
                        "SMS FAILED ADDRESS_REFUSED +4" + phone + " 1 0",
                        "SMS FAILED ADDRESS_REFUSED " + phone + " 0 0");
        assertThat(provider.receivedFor("4" + phone)).hasSize(1);
    }

    @Test
    void turnsIntoAnEmailOnceTheProviderHasSaidNotNow() {
        addCar("CJ 12 STF", addCustomer("SMS", true, true));
        provider.reactTo("4" + phone, SmsServer.answering(200, NO_MONEY));
        messenger.planAndSend(owner.shopId());
        assertThat(states()).containsExactly("EMAIL WAITING +4" + phone + " 1 0");
        assertThat(mailbox.unopened(email)).isEmpty();
        provider.takeAgain("4" + phone);

        clock.advance(Duration.ofMinutes(6));
        messenger.send();

        assertThat(states()).containsExactly("EMAIL SENT " + email + " 2 0");
        assertThat(mailbox.unopened(email)).hasSize(1);
        assertThat(provider.receivedFor("4" + phone)).hasSize(1);
    }

    /** The provider would refuse the same id a second time, so it has to be the same. */
    @Test
    void triesTheSameSmsAgainWithoutAnotherWay() {
        addCar("CJ 12 STF", addCustomer("SMS", true, false));
        provider.reactTo("4" + phone, SmsServer.answering(200, NO_MONEY));
        messenger.planAndSend(owner.shopId());
        assertThat(states()).containsExactly("SMS WAITING +4" + phone + " 1 0");
        provider.takeAgain("4" + phone);

        clock.advance(Duration.ofMinutes(4));
        messenger.send();
        assertThat(provider.receivedFor("4" + phone)).hasSize(1);
        clock.advance(Duration.ofMinutes(2));
        messenger.send();

        assertThat(states()).containsExactly("SMS SENT +4" + phone + " 2 1");
        String id = jdbc.sql("SELECT replace(id::text, '-', '') FROM customer_messages WHERE shop_id = ?")
                .param(owner.shopId())
                .query(String.class)
                .single();
        assertThat(provider.receivedFor("4" + phone))
                .extracting(request -> request.parameters().get("idx"))
                .containsExactly(id, id);
    }

    /** It would cost money because of trouble that passes. */
    @Test
    void neverTurnsAnEmailIntoAnSmsWhileTheMailServerSaysNo() {
        UUID ana = addCustomer("EMAIL", true, true);
        addCar("CJ 12 STF", ana);
        mailServer.refuse(email, "450 4.2.0 greylisted");
        messenger.planAndSend(owner.shopId());
        api.put("/customers/" + ana)
                .as(owner)
                .json(with(customer("SMS", true, true), "version", 0))
                .send()
                .expect(200);
        clock.advance(Duration.ofMinutes(6));
        messenger.send();
        assertThat(states()).containsExactly("EMAIL WAITING " + email + " 2 0");
        mailServer.takeAgain(email);

        clock.advance(Duration.ofMinutes(11));
        messenger.send();

        assertThat(states()).containsExactly("EMAIL SENT " + email + " 3 0");
        assertThat(provider.receivedFor("4" + phone)).isEmpty();
    }

    /** By neither way, not on this day and not on the next. */
    @ParameterizedTest
    @ValueSource(strings = {"hangs", "breaks in the middle", "hangs up", "says 502", "redirects", "says 999"})
    void neverLeavesAgainWithoutAnAnswer(String what) {
        addCar("CJ 12 STF", addCustomer("SMS", true, true));
        provider.reactTo(
                "4" + phone,
                switch (what) {
                    case "hangs" -> provider.hanging();
                    case "breaks in the middle" -> SmsServer.breakingInTheMiddle();
                    case "hangs up" -> SmsServer.hangingUp();
                    case "says 502" -> SmsServer.answering(502, "");
                    case "redirects" -> SmsServer.redirectingTo(provider.url() + "/other");
                    default -> SmsServer.answering(200, "{\"error\":999}");
                });
        messenger.planFor(owner.shopId());

        instance(mailer).sendDue();

        assertNeverLeavesAgain(1);
        assertThat(usage()).as("may be billed").contains("\"used\":1");
    }

    /** Whatever ends the process, before or after the provider was asked. */
    @Test
    void neverLeavesAgainAfterItWasTakenAndNotNoted() {
        addCar("CJ 12 STF", addCustomer("SMS", true, true));
        messenger.planFor(owner.shopId());
        DueMessage due = queue.findDue().getFirst();

        assertThat(TenantScope.inShop(due.shopId(), () -> outbox.take(due.shopId(), due.id(), run())))
                .isPresent();

        assertNeverLeavesAgain(0);
    }

    /** A provider that hangs costs one customer their SMS, and nobody their email. */
    @Test
    void pausesOnlySmsAfterAnSmsWithoutAnAnswer() {
        addCar("CJ 12 STF", addCustomer("SMS", true, false));
        String silent = phone;
        phone = Bodies.newPhone();
        addCar("CJ 13 STF", addCustomer("SMS", true, true));
        email = Bodies.newEmail();
        String waits = phone;
        phone = Bodies.newPhone();
        addCar("CJ 14 STF", addCustomer("EMAIL", false, true));
        provider.reactTo("4" + silent, SmsServer.answering(502, ""));
        messenger.planFor(owner.shopId());
        MessageJob instance = instance(mailer);

        instance.sendDue();

        assertThat(states()).contains("SMS UNKNOWN +4" + silent + " 1 1", "EMAIL SENT " + email + " 1 0");
        assertThat(provider.receivedFor("4" + waits)).isEmpty();
        assertThat(messages("?status=WAITING")).singleElement().satisfies(each -> {
            assertThat(each.get("channel").stringValue()).isEqualTo("SMS");
            assertThat(each.get("dueAt").stringValue()).startsWith("2027-01-12T08:05:0");
        });
        clock.moveTo(Instant.parse("2027-01-12T08:06:00Z"));
        instance.sendDue();
        assertThat(provider.receivedFor("4" + waits)).hasSize(1);
    }

    @Test
    void pausesOnlyEmailAfterAnEmailWithoutAnAnswer() {
        addCar("CJ 12 STF", addCustomer("EMAIL", false, true));
        email = Bodies.newEmail();
        addCar("CJ 13 STF", addCustomer("EMAIL", true, true));
        phone = Bodies.newPhone();
        addCar("CJ 14 STF", addCustomer("SMS", true, false));
        messenger.planFor(owner.shopId());

        try (var silent = new SilentServer()) {
            instance(Mailers.to(silent.port())).sendDue();
        }

        assertThat(states()).contains("SMS SENT +4" + phone + " 1 1");
        assertThat(messages("?status=UNKNOWN")).hasSize(1);
        // It does not become an SMS, although it could.
        assertThat(messages("?status=WAITING"))
                .extracting(each -> each.get("channel").stringValue())
                .containsExactly("EMAIL");
    }

    /** One part is left, and an SMS about a moved appointment has two. */
    @Test
    void sendsAllPartsOfAnSmsOrNone() {
        jdbc.sql("UPDATE shops SET name = 'Service Auto Popescu si Fiii' WHERE id = ?")
                .param(owner.shopId())
                .update();
        UUID ana = addCustomer("SMS", true, false);
        UUID visit = book(ana);
        clock.advance(Duration.ofMinutes(6));
        messenger.send();
        assertThat(usage()).contains("\"used\":1,");
        use(owner.shopId(), 98, "2027-01-12T08:00:00Z");
        owner = shops.signIn(owner.email(), owner.password());

        api.put("/appointments/" + visit)
                .as(owner)
                .json(with(with(appointment(ana), "day", "2027-01-20"), "version", 0))
                .send()
                .expect(200);
        clock.advance(Duration.ofMinutes(6));
        messenger.send();

        assertThat(states()).contains("SMS SKIPPED SHOP_LIMIT 0 0");
        assertThat(usage()).contains("\"used\":99,");
        assertThat(provider.receivedFor("4" + phone)).hasSize(1);
    }

    @ParameterizedTest
    @CsvSource({"99, SMS SENT", "100, EMAIL SENT", "101, EMAIL SENT"})
    void turnsIntoAnEmailOnceTheMonthIsUsedUp(int used, String outcome) {
        use(owner.shopId(), used, "2027-01-01T08:00:00Z");
        addCar("CJ 12 STF", addCustomer("SMS", true, true));

        messenger.planAndSend(owner.shopId());

        assertThat(states()).singleElement().asString().startsWith(outcome);
    }

    /** In Bucharest it is midnight at 22:00 UTC. What was planned in January and left in February counts for February. */
    @Test
    void startsAnewWithEachMonthOnTheClockOfTheShop() {
        use(owner.shopId(), 60, "2026-12-31T22:00:00Z");
        use(owner.shopId(), 40, "2027-01-31T21:59:59Z");
        use(owner.shopId(), 7, "2026-12-31T21:59:59Z");
        use(owner.shopId(), 3, "2027-01-31T22:00:00Z");

        clock.moveTo(Instant.parse("2027-01-31T21:59:30Z"));
        assertThat(usage()).contains("\"used\":103,");
        clock.moveTo(Instant.parse("2027-01-31T22:00:10Z"));
        assertThat(usage()).contains("\"used\":3,");

        addCar("CJ 12 STF", addCustomer("SMS", true, false), "2027-03-03");
        clock.moveTo(Instant.parse("2027-02-01T08:00:00Z"));
        messenger.planAndSend(owner.shopId());
        assertThat(states()).containsExactly("SMS SENT +4" + phone + " 1 1");
    }

    /** Both have found one part left, if they do not take turns. */
    @Test
    void doesNotPassTheMonthWithTwoAtOnce() {
        use(owner.shopId(), 99, "2027-01-12T08:00:00Z");
        addCar("CJ 12 STF", addCustomer("SMS", true, false));
        phone = Bodies.newPhone();
        addCar("CJ 13 STF", addCustomer("SMS", true, false));
        messenger.planFor(owner.shopId());
        List<DueMessage> due = queue.findDue();
        assertThat(due).hasSize(2);

        // The first has counted, and has not finished when the second comes.
        try (var second = Executors.newSingleThreadExecutor()) {
            TenantScope.inShop(
                    owner.shopId(),
                    () -> transaction.executeWithoutResult(status -> {
                        assertThat(outbox.take(owner.shopId(), due.getFirst().id(), run()))
                                .isPresent();
                        var other = second.submit(() -> TenantScope.inShop(
                                owner.shopId(),
                                () -> outbox.take(owner.shopId(), due.getLast().id(), run())));
                        await().until(() -> other.isDone() || somebodyWaitsForALock());
                    }));
        }

        assertThat(usage()).contains("\"used\":100,");
        assertThat(states()).contains("SMS SKIPPED SHOP_LIMIT 0 0");
    }

    @Test
    void sendsEachSmsOnceWithTwoInstancesAndStopsAtTheLimit() throws Exception {
        use(owner.shopId(), 90, "2027-01-12T08:00:00Z");
        List<String> phones = new ArrayList<>();
        for (int i = 10; i < 30; i++) {
            phone = Bodies.newPhone();
            phones.add(phone);
            addCar("CJ " + i + " STF", addCustomer("SMS", true, false));
        }
        try (var instances = Executors.newFixedThreadPool(2)) {
            Callable<Void> instance = () -> {
                for (int run = 0; run < 4; run++) {
                    messenger.planFor(owner.shopId());
                    job.sendDue();
                }
                return null;
            };
            for (var done : instances.invokeAll(List.of(instance, instance))) {
                done.get();
            }
        }
        messenger.send();

        assertThat(phones.stream().map(each -> provider.receivedFor("4" + each).size()))
                .containsOnly(0, 1)
                .filteredOn(times -> times == 1)
                .hasSize(10);
        assertThat(usage()).contains("\"used\":100,");
    }

    /** The mistake of one shop, or ours, costs no more than that. */
    @Test
    void stopsAllShopsAtTheLimitOfTheDay() {
        UUID other = shops.registerOwner().shopId();
        // One run counts its own as well: the first of the two takes the last one.
        use(other, 999, "2027-01-11T08:30:00Z");
        addCar("CJ 12 STF", addCustomer("SMS", true, false));
        email = Bodies.newEmail();
        phone = Bodies.newPhone();
        addCar("CJ 13 STF", addCustomer("SMS", true, true));

        messenger.planFor(owner.shopId());
        job.sendDue();

        assertThat(states()).extracting(state -> state.split(" ")[0]).containsExactlyInAnyOrder("SMS", "EMAIL");
        phone = Bodies.newPhone();
        addCar("CJ 14 STF", addCustomer("SMS", true, false));
        String waits = phone;
        messenger.planAndSend(owner.shopId());
        assertThat(provider.receivedFor("4" + waits)).isEmpty();

        // 24 hours after most of them
        clock.moveTo(Instant.parse("2027-01-12T08:31:00Z"));
        owner = shops.signIn(owner.email(), owner.password());
        phone = Bodies.newPhone();
        addCar("CJ 15 STF", addCustomer("SMS", true, false));
        messenger.planAndSend(owner.shopId());
        assertThat(states()).contains("SMS SENT +4" + phone + " 1 1", "SMS SENT +4" + waits + " 1 1");
    }

    /** Ten parts in all, and not ten in each of two months. */
    @Test
    void givesANewShopTenPartsForItsFirstTwoWeeks() {
        openSince("2027-01-20T08:00:00Z");
        use(owner.shopId(), 9, "2027-01-25T08:00:00Z");
        clock.moveTo(Instant.parse("2027-02-02T08:00:00Z"));
        owner = shops.signIn(owner.email(), owner.password());
        addCar("CJ 12 STF", addCustomer("SMS", true, false), "2027-03-04");
        messenger.planAndSend(owner.shopId());
        assertThat(usage()).isEqualTo("{\"available\":true,\"used\":10,\"limit\":10,\"countedUntil\":\"2027-02-03\"}");
        phone = Bodies.newPhone();
        addCar("CJ 13 STF", addCustomer("SMS", true, false), "2027-03-04");
        email = Bodies.newEmail();
        phone = Bodies.newPhone();
        addCar("CJ 14 STF", addCustomer("SMS", true, true), "2027-03-04");
        messenger.planAndSend(owner.shopId());
        assertThat(states()).contains("SMS SKIPPED SHOP_LIMIT 0 0", "EMAIL SENT " + email + " 1 0");

        // From now on the month counts.
        clock.moveTo(Instant.parse("2027-02-03T08:00:00Z"));
        assertThat(usage()).isEqualTo("{\"available\":true,\"used\":1,\"limit\":100,\"countedUntil\":\"2027-03-01\"}");
    }

    /** Opened on the 21st, half an hour after midnight on the clock of the shop, which in UTC is the day before. */
    @Test
    void saysOnWhichDayOfTheShopTheNumbersBeginAnew() {
        openSince("2027-01-20T22:30:00Z");
        clock.moveTo(Instant.parse("2027-02-03T22:29:00Z"));
        assertThat(usage()).endsWith("\"limit\":10,\"countedUntil\":\"2027-02-04\"}");
        clock.moveTo(Instant.parse("2027-02-03T22:31:00Z"));
        assertThat(usage()).endsWith("\"limit\":100,\"countedUntil\":\"2027-03-01\"}");

        // Midnight of the last day of a year, and the month is another one.
        clock.moveTo(Instant.parse("2027-12-31T21:59:00Z"));
        assertThat(usage()).endsWith("\"countedUntil\":\"2028-01-01\"}");
        clock.moveTo(Instant.parse("2027-12-31T22:01:00Z"));
        assertThat(usage()).endsWith("\"countedUntil\":\"2028-02-01\"}");
    }

    /** They began to leave at 10:00 today, so there is room from 10:00 tomorrow. */
    @Test
    void waitsWithAReminderUntilThereIsRoomForAllShopsAgain() {
        useUpTheDay("2027-01-12T08:00:00Z");
        addCar("CJ 12 STF", addCustomer("SMS", true, false));
        String late = phone;
        phone = Bodies.newPhone();
        // Today is the last day of the first time for reminding of it.
        addCar("CJ 13 STF", addCustomer("SMS", true, false), "2027-01-27");
        phone = Bodies.newPhone();
        book(addCustomer("SMS", true, false));
        clock.moveTo(Instant.parse("2027-01-12T08:10:00Z"));

        messenger.planAndSend(owner.shopId());

        assertThat(messages("?status=WAITING")).singleElement().satisfies(each -> {
            assertThat(each.get("channel").stringValue()).isEqualTo("SMS");
            assertThat(each.get("dueAt").stringValue()).startsWith("2027-01-13T08:00:01");
        });
        assertThat(messages("?status=SKIPPED"))
                .extracting(each -> each.get("kind").stringValue() + " "
                        + each.get("reason").stringValue())
                .containsExactlyInAnyOrder("INSPECTION SHOP_LIMIT", "APPOINTMENT SHOP_LIMIT");
        clock.moveTo(Instant.parse("2027-01-13T08:00:10Z"));
        messenger.planAndSend(owner.shopId());
        assertThat(provider.receivedFor("4" + late)).hasSize(1);
    }

    /** Its own limit is another thing: the next month is too far away. */
    @Test
    void doesNotWaitForTheNextMonthOfTheShop() {
        useUpTheDay("2027-01-12T08:00:00Z");
        use(owner.shopId(), 100, "2027-01-04T08:00:00Z");
        addCar("CJ 12 STF", addCustomer("SMS", true, false));

        messenger.planAndSend(owner.shopId());

        assertThat(states()).containsExactly("SMS SKIPPED SHOP_LIMIT 0 0");
    }

    /** All of them go out of the way with the first, and nobody is told that something is stuck. */
    @Test
    void holdsUpNobodyWithWhatWaitsForRoom() {
        useUpTheDay("2027-01-12T08:00:00Z");
        for (int i = 10; i < 30; i++) {
            phone = Bodies.newPhone();
            addCar("CJ " + i + " STF", addCustomer("SMS", true, false));
        }
        String both = Bodies.newEmail();
        email = both;
        phone = Bodies.newPhone();
        addCar("CJ 30 STF", addCustomer("SMS", true, true));
        messenger.planFor(owner.shopId());
        // The provider has refused one from the middle before.
        jdbc.sql("""
                        UPDATE customer_messages SET attempts = 1
                         WHERE id = (SELECT id FROM customer_messages WHERE shop_id = ? ORDER BY id OFFSET 10 LIMIT 1)""").param(owner.shopId()).update();

        job.sendDue();

        assertThat(jdbc.sql(
                                "SELECT count(*) FROM customer_messages WHERE shop_id = ? AND status = 'WAITING' AND due_at > ?")
                        .param(owner.shopId())
                        .param(SqlTime.utc(Instant.parse("2027-01-13T07:59:00Z")))
                        .query(Long.class)
                        .single())
                .isEqualTo(20);
        messenger.send();
        assertThat(mailbox.unopened(both)).hasSize(1);
        clock.moveTo(Instant.parse("2027-01-12T17:00:00Z"));
        assertThat(metrics.get("carservice.messages.waiting").gauge().value()).isZero();
    }

    /** What the audit has shown: 30 messages of two parts from each, and an honest shop could send no SMS that day. */
    @Test
    void leavesRoomForTheOthersWhateverSeventeenNewShopsDo() {
        String honest = phone;
        addCar("CJ 12 STF", addCustomer("SMS", true, false));
        Session honestOwner = owner;
        // One in full, and what it got through is what the other 16 get through.
        owner = shops.registerOwner();
        shops.tellCustomersAbout(owner, "INSPECTION");
        for (int i = 10; i < 45; i++) {
            phone = Bodies.newPhone();
            addCar("CJ " + i + " STF", addCustomer("SMS", true, false));
        }
        messenger.planAndSend(owner.shopId());
        int parts = api.get("/shop/settings")
                .as(shops.signIn(owner.email(), owner.password()))
                .send()
                .json()
                .get("sms")
                .get("used")
                .intValue();
        assertThat(parts).isEqualTo(10);
        for (int i = 0; i < 16; i++) {
            use(shops.registerOwner().shopId(), parts, "2027-01-12T08:00:00Z");
        }

        owner = honestOwner;
        messenger.planAndSend(owner.shopId());

        assertThat(provider.receivedFor("4" + honest)).hasSize(1);
        assertThat(shareOfDay()).isEqualTo(0.171);
    }

    /**
     * What the pages say first, and then what the jobs do. Once the ten parts of a new shop are used, and once the day of all
     * shops, where a reminder leaves tomorrow.
     */
    @ParameterizedTest
    @CsvSource(
            nullValues = "-",
            value = {
                // The limit, whether emails reach them, when the inspection expires. Then what the pages say of the car
                // and
                // of an appointment in a week, and what becomes of the messages about both
                "of a new shop, false, 2027-02-11, 2027-02-04 SMS, LIMIT, SKIPPED SHOP_LIMIT, SKIPPED SHOP_LIMIT",
                "of a new shop, true, 2027-02-11, 2027-01-12 EMAIL, CONFIRMED EMAIL, SENT, SENT",
                "of all shops, false, 2027-02-11, 2027-01-13 SMS, REMINDER SMS, WAITING 2027-01-13, SKIPPED SHOP_LIMIT",
                "of all shops, true, 2027-02-11, 2027-01-12 EMAIL, CONFIRMED EMAIL, SENT, SENT",
                "of all shops, false, 2027-01-27, 2027-01-20 SMS, REMINDER SMS, SKIPPED SHOP_LIMIT, SKIPPED SHOP_LIMIT",
                "none, false, 2027-02-11, 2027-01-12 SMS, CONFIRMED SMS, SENT, SENT"
            })
    void doesWhatThePagesHaveSaid(
            String limit,
            boolean emailToo,
            String expiresOn,
            String saidOfTheCar,
            String saidOfTheVisit,
            String doneAboutTheCar,
            String doneAboutTheVisit) {
        switch (limit) {
            case "of a new shop" -> {
                openSince("2027-01-10T08:00:00Z");
                use(owner.shopId(), 10, "2027-01-11T09:00:00Z");
            }
            case "of all shops" -> useUpTheDay("2027-01-12T08:00:00Z");
            default -> openSince("2027-01-10T08:00:00Z");
        }
        UUID ana = addCustomer("SMS", true, emailToo);
        UUID visit = book(ana);
        UUID car = jdbc.sql("SELECT id FROM vehicles WHERE customer_id = ?")
                .param(ana)
                .query(UUID.class)
                .single();
        jdbc.sql("UPDATE vehicles SET inspection_expires_on = ?::date WHERE id = ?")
                .params(expiresOn, car)
                .update();
        clock.moveTo(Instant.parse("2027-01-12T08:06:00Z"));

        JsonNode page = outlook("/vehicles/" + car);
        assertThat(nextInspectionOn(page)).isEqualTo(saidOfTheCar);
        JsonNode announced = outlook("/appointments/" + visit).get("now");
        assertThat(
                        announced.has("barrier")
                                ? announced.get("barrier").stringValue()
                                : announced.get("message").get("news").stringValue() + " "
                                        + announced
                                                .get("message")
                                                .get("channel")
                                                .stringValue())
                .isEqualTo(saidOfTheVisit);

        messenger.planAndSend(owner.shopId());

        assertThat(outcomeOf("INSPECTION")).isEqualTo(doneAboutTheCar);
        assertThat(outcomeOf("APPOINTMENT")).isEqualTo(doneAboutTheVisit);
        if (doneAboutTheCar.startsWith("WAITING")) {
            assertThat(outlook("/vehicles/" + car).toString())
                    .contains("\"channel\":\"SMS\",\"status\":\"WAITING\",\"at\":\"2027-01-13T08:00:01");
        } else if (doneAboutTheCar.startsWith("SKIPPED")) {
            // The first one is dropped, so the page has named the second.
            clock.moveTo(Instant.parse(saidOfTheCar.substring(0, 10) + "T08:01:00Z"));
            messenger.planAndSend(owner.shopId());
            assertThat(provider.receivedFor("4" + phone)).hasSize(1);
        }
    }

    private JsonNode outlook(String of) {
        owner = shops.signIn(owner.email(), owner.password());
        return api.get(of + "/outlook").as(owner).send().expect(200).json();
    }

    private static String nextInspectionOn(JsonNode page) {
        for (JsonNode item : page.get("items")) {
            if (item.get("kind").stringValue().equals("INSPECTION") && item.has("next")) {
                return item.get("next").get("day").stringValue() + " "
                        + item.get("next").get("channel").stringValue();
            }
        }
        return null;
    }

    /** With the day on which it leaves, if it waits. */
    private String outcomeOf(String kind) {
        return jdbc.sql("""
                        SELECT concat_ws(' ', status, reason, CASE WHEN status = 'WAITING' THEN left(due_at::text, 10) END)
                          FROM customer_messages WHERE shop_id = ? AND kind = ? AND customer_id IS NOT NULL""").params(owner.shopId(), kind).query(String.class).single();
    }

    @Test
    void saysHowMuchOfTheDayIsUsed() {
        assertThat(shareOfDay()).isZero();
        use(shops.registerOwner().shopId(), 800, "2027-01-11T08:30:00Z");
        assertThat(shareOfDay()).isEqualTo(0.8);
        clock.moveTo(Instant.parse("2027-01-12T08:31:00Z"));
        assertThat(shareOfDay()).isZero();
    }

    /** What the provider has refused does not take the room of another one in the same run. */
    @Test
    void doesNotCountWhatWasRefused() {
        use(shops.registerOwner().shopId(), 999, "2027-01-12T07:00:00Z");
        provider.reactTo("4" + phone, SmsServer.answering(200, NO_MONEY));
        addCar("CJ 12 STF", addCustomer("SMS", true, false));
        phone = Bodies.newPhone();
        addCar("CJ 13 STF", addCustomer("SMS", true, false));

        messenger.planFor(owner.shopId());
        job.sendDue();

        assertThat(states()).contains("SMS SENT +4" + phone + " 1 1");
        assertThat(usage()).contains("\"used\":1,");
    }

    /** Three by SMS and two by email are five. */
    @Test
    void writesAtMostFiveTimesADayToOneCustomerWhicheverWay() {
        UUID ana = addCustomer("SMS", true, true);
        use(owner.shopId(), 97, "2027-01-12T07:00:00Z");
        for (int i = 10; i < 17; i++) {
            addCar("CJ " + i + " STF", ana);
        }

        messenger.planAndSend(owner.shopId());

        assertThat(provider.receivedFor("4" + phone)).hasSize(3);
        assertThat(mailbox.unopened(email)).hasSize(2);
        assertThat(states())
                .filteredOn(state -> state.contains("SKIPPED CUSTOMER_LIMIT"))
                .hasSize(2);
    }

    /** One person, whom the shop has noted five times. The month has room for three, so some go by email. */
    @Test
    void writesAtMostFiveTimesADayToOneNumberHoweverItIsWritten() {
        String number = phone;
        String digits = phone.substring(1);
        List<String> typed = List.of(
                phone,
                "+40 " + digits,
                "0040" + digits,
                "0" + digits.substring(0, 3) + " " + digits.substring(3),
                "+40 (0)" + digits);
        for (int i = 0; i < typed.size(); i++) {
            phone = typed.get(i);
            UUID one = addCustomer("SMS", true, true);
            addCar("CJ " + (10 + i) + " STF", one);
            addCar("CJ " + (20 + i) + " STF", one);
        }
        use(owner.shopId(), 97, "2027-01-12T07:00:00Z");

        messenger.planAndSend(owner.shopId());

        assertThat(provider.receivedFor("4" + number)).hasSize(3);
        assertThat(mailbox.unopened(email)).hasSize(2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"+40 ", "+40 (0)"})
    void stopsForEverybodyWithTheSameNumber(String code) {
        addCar("CJ 12 STF", addCustomer("SMS", true, false));
        messenger.planAndSend(owner.shopId());
        String text = provider.receivedFor("4" + phone).getFirst().text();
        String number = phone;
        phone = code + phone.substring(1);
        email = Bodies.newEmail();
        addCar("CJ 13 STF", addCustomer("SMS", true, true));
        messenger.planFor(owner.shopId());
        assertThat(messages("?status=WAITING")).hasSize(1);

        api.post("/messages/link/stop")
                .json(Bodies.link(text.substring(text.indexOf('#') + 1)))
                .send()
                .expect(204);
        messenger.planAndSend(owner.shopId());

        assertThat(provider.receivedFor("4" + number)).hasSize(1);
        assertThat(mailbox.unopened(email)).isEmpty();
        assertThat(messages("?status=SKIPPED"))
                .extracting(each -> each.get("reason").stringValue())
                .containsExactly("STOPPED");
    }

    /** Whichever of the two has the link, and whichever comes first in the field. */
    @ParameterizedTest
    @CsvSource({"true, false", "false, false", "true, true", "false, true"})
    void stopsForACustomerWithTwoNumbersInOneField(boolean linkOfTheOneWithTwo, boolean secondInTheField) {
        String number = phone;
        String other = Bodies.newPhone();
        String two = secondInTheField ? other + " / " + phone : "+4" + phone + " / " + other;
        phone = linkOfTheOneWithTwo ? two : number;
        addCar("CJ 12 STF", addCustomer("SMS", true, false));
        messenger.planAndSend(owner.shopId());
        String sentTo = linkOfTheOneWithTwo && secondInTheField ? other : number;
        String text = provider.receivedFor("4" + sentTo).getFirst().text();
        phone = linkOfTheOneWithTwo ? number : two;
        email = Bodies.newEmail();
        UUID second = addCustomer("SMS", true, true);
        addCar("CJ 13 STF", second);
        messenger.planFor(owner.shopId());

        api.post("/messages/link/stop")
                .json(Bodies.link(text.substring(text.indexOf('#') + 1)))
                .send()
                .expect(204);
        messenger.planAndSend(owner.shopId());

        assertThat(provider.receivedFor("4" + number).size()
                        + provider.receivedFor("4" + other).size())
                .isOne();
        assertThat(mailbox.unopened(email)).isEmpty();
        assertThat(api.get("/customers/" + second)
                        .as(owner)
                        .send()
                        .expect(200)
                        .json()
                        .propertyNames())
                .contains("messagesStoppedAt")
                .doesNotContain("smsConsentAt", "emailConsentAt");
    }

    /** To the first, and both the limit and a refusal go by that one. */
    @Test
    void knowsTheFirstOfTwoNumbersAgain() {
        String number = phone;
        phone = number + " / " + Bodies.newPhone();
        for (int i = 10; i < 14; i++) {
            addCar("CJ " + i + " STF", addCustomer("SMS", true, false));
        }
        phone = number;
        addCar("CJ 14 STF", addCustomer("SMS", true, false));
        addCar("CJ 15 STF", addCustomer("SMS", true, false));
        messenger.planAndSend(owner.shopId());
        assertThat(provider.receivedFor("4" + number)).hasSize(5);

        String refused = Bodies.newPhone();
        provider.reactTo("4" + refused, SmsServer.answering(200, BLOCKED));
        phone = refused;
        addCar("CJ 16 STF", addCustomer("SMS", true, false));
        messenger.planAndSend(owner.shopId());
        phone = "+4" + refused + " / " + number;
        addCar("CJ 17 STF", addCustomer("SMS", true, false));
        messenger.planAndSend(owner.shopId());
        assertThat(provider.receivedFor("4" + refused)).hasSize(1);
        assertThat(states()).contains("SMS FAILED ADDRESS_REFUSED " + phone + " 0 0");
    }

    @Test
    void asksNobodyAboutANumberThatWasRefusedForSomebodyElse() {
        provider.reactTo("4" + phone, SmsServer.answering(200, BLOCKED));
        addCar("CJ 12 STF", addCustomer("SMS", true, false));
        messenger.planAndSend(owner.shopId());
        String number = phone;
        phone = "+40 (0)" + phone.substring(1);
        addCar("CJ 13 STF", addCustomer("SMS", true, false));
        messenger.planAndSend(owner.shopId());

        assertThat(provider.receivedFor("4" + number)).hasSize(1);
        assertThat(states()).contains("SMS FAILED ADDRESS_REFUSED " + phone + " 0 0");
    }

    /** A new shop has 30 a day. */
    @Test
    void doesNotUseUpTheDayWithNumbersThatNobodyWasAskedAbout() {
        openSince("2027-01-10T08:00:00Z");
        for (int i = 0; i < 35; i++) {
            phone = "0264 123 " + (100 + i);
            addCar("CJ " + (10 + i) + " STF", addCustomer("SMS", true, false));
        }
        messenger.planAndSend(owner.shopId());
        assertThat(states()).hasSize(35).allMatch(state -> state.startsWith("SMS FAILED ADDRESS_REFUSED 0264 123"));

        phone = Bodies.newPhone();
        addCar("CJ 99 STF", addCustomer("SMS", true, false));
        messenger.planAndSend(owner.shopId());

        assertThat(provider.receivedFor("4" + phone)).hasSize(1);
    }

    @Test
    void tellsOfAnAppointmentBySms() {
        UUID ana = addCustomer("SMS", true, false);
        book(ana);
        assertThat(messages("?status=WAITING"))
                .extracting(each -> each.get("channel").stringValue())
                .containsExactly("SMS");

        clock.advance(Duration.ofMinutes(6));
        messenger.send();

        assertThat(provider.receivedFor("4" + phone))
                .singleElement()
                .satisfies(request -> assertThat(request.text())
                        .startsWith("Auto Popescu: te asteptam marti 19.01.2027 la 10:00 cu ")
                        .contains(". Tel 0700000100. Stop: https://carservice.test/m#"));
    }

    @Test
    void namesNeitherTheTokenNorAPhoneInTheLog(CapturedOutput log) {
        for (String body : List.of(
                BLOCKED,
                NO_MONEY,
                "{\"invalid_numbers\":[{\"number\":\"4" + phone + "\"}],\"error\":13,\"message\":\"4" + phone + "\"}",
                "4" + phone + " sms-token-of-the-tests")) {
            provider.reactTo("4" + phone, SmsServer.answering(200, body));
            addCar("CJ 12 STF", addCustomer("SMS", true, false));
            instanceSends();
            jdbc.sql("DELETE FROM customer_messages WHERE shop_id = ?")
                    .param(owner.shopId())
                    .update();
            jdbc.sql(
                            "UPDATE vehicles SET inspection_expires_on = NULL, license_plate = right(id::text, 12) WHERE shop_id = ?")
                    .param(owner.shopId())
                    .update();
        }

        assertThat(provider.receivedFor("4" + phone)).hasSize(4);
        assertThat(log)
                .contains("SMSAPI did not take an SMS: error 57", "did not arrive for certain: NO_ANSWER")
                .doesNotContain(phone, "sms-token-of-the-tests", "CJ12STF", "/m#");
    }

    @Test
    void leavesNoNumberBehindAfterAnErasure() {
        UUID ana = addCustomer("SMS", true, false);
        addCar("CJ 12 STF", ana);
        messenger.planAndSend(owner.shopId());
        assertThat(SharedPostgres.dump()).contains("+4" + phone);

        shops.eraseCustomer(owner, ana);

        assertThat(SharedPostgres.dump()).doesNotContain(phone);
        assertThat(usage()).contains("\"used\":1,");
    }

    @Test
    void countsTheAnswersOfTheProvider() {
        double accepted = answers("accepted");
        double refused = answers("refused");
        double unknown = answers("unknown");
        for (String body : List.of(BLOCKED, "{\"error\":999}", "{\"list\":[{\"id\":\"1\"}]}")) {
            phone = Bodies.newPhone();
            provider.reactTo("4" + phone, SmsServer.answering(200, body));
            addCar("CJ " + (10 + body.length()) + " STF", addCustomer("SMS", true, false));
            instanceSends();
        }

        assertThat(answers("accepted")).isEqualTo(accepted + 1);
        assertThat(answers("refused")).isEqualTo(refused + 1);
        assertThat(answers("unknown")).isEqualTo(unknown + 1);
    }

    private void instanceSends() {
        messenger.planFor(owner.shopId());
        instance(mailer).sendDue();
    }

    private boolean somebodyWaitsForALock() {
        return jdbc.sql("SELECT EXISTS (SELECT FROM pg_locks WHERE NOT granted)")
                .query(Boolean.class)
                .single();
    }

    private static SendingRun run() {
        return new SendingRun(Map.of(), new SmsRoom(1000, Instant.EPOCH));
    }

    /** One of its own, so that its pause ends with the test. */
    private MessageJob instance(Mailer itsMailer) {
        return new MessageJob(planner, queue, outbox, itsMailer, Optional.of(sms), numbers, shopRows, switches, clock);
    }

    private void assertNeverLeavesAgain(int asked) {
        assertThat(states()).containsExactly("SMS UNKNOWN +4" + phone + " 1 1");
        for (String time : List.of("2027-01-12T08:30:00Z", "2027-01-12T15:00:00Z", "2027-01-13T08:00:00Z")) {
            clock.moveTo(Instant.parse(time));
            messenger.planAndSend(owner.shopId());
        }
        assertThat(states()).containsExactly("SMS UNKNOWN +4" + phone + " 1 1");
        assertThat(provider.receivedFor("4" + phone)).hasSize(asked);
        assertThat(mailbox.unopened(email)).isEmpty();
    }

    private double answers(String outcome) {
        return metrics.get("carservice.messages")
                .tags("channel", "SMS", "outcome", outcome)
                .counter()
                .count();
    }

    private double shareOfDay() {
        return metrics.get("carservice.messages.sms.day").gauge().value();
    }

    private void openSince(String moment) {
        jdbc.sql("UPDATE shops SET created_at = ?::timestamptz WHERE id = ?")
                .params(moment, owner.shopId())
                .update();
    }

    /** By another shop, in one second each. */
    private void useUpTheDay(String from) {
        UUID other = shops.registerOwner().shopId();
        Instant start = Instant.parse(from);
        for (int i = 0; i < 10; i++) {
            use(other, 100, start.plusSeconds(i).toString());
        }
    }

    /** So many parts that were handed over at this moment, and planned a week before. */
    private void use(UUID shop, int parts, String handedOverAt) {
        jdbc.sql("""
                        INSERT INTO customer_messages (id, shop_id, kind, channel, status, due_at, expires_at, attempts, parts,
                                                       created_at)
                        SELECT gen_random_uuid(), ?, 'INSPECTION', 'SMS', 'SENT', left_at, left_at, 1, ?, left_at - interval '7 days'
                          FROM (SELECT ?::timestamptz AS left_at) AS moment""").params(shop, parts, handedOverAt).update();
    }

    /** Channel, state, reason, address, attempts and parts of each message that names a customer or has no address. */
    private List<String> states() {
        return jdbc.sql("""
                        SELECT concat_ws(' ', channel, status, reason, recipient, attempts, parts) FROM customer_messages
                         WHERE shop_id = ? AND customer_id IS NOT NULL ORDER BY 1""").param(owner.shopId()).query(String.class).list();
    }

    private String usage() {
        owner = shops.signIn(owner.email(), owner.password());
        return api.get("/shop/settings")
                .as(owner)
                .send()
                .expect(200)
                .json()
                .get("sms")
                .toString();
    }

    private List<JsonNode> messages(String filter) {
        owner = shops.signIn(owner.email(), owner.password());
        List<JsonNode> found = new ArrayList<>();
        api.get("/messages" + filter)
                .as(owner)
                .send()
                .expect(200)
                .json()
                .get("items")
                .forEach(found::add);
        return found;
    }

    private UUID addCustomer(String preferred, boolean smsConsent, boolean emailConsent) {
        return api.post("/customers")
                .as(owner)
                .json(customer(preferred, smsConsent, emailConsent))
                .send()
                .expect(201)
                .id();
    }

    private Map<String, Object> customer(String preferred, boolean smsConsent, boolean emailConsent) {
        Map<String, Object> body = new HashMap<>(Bodies.newCustomer());
        body.put("preferredChannel", preferred);
        body.put("smsConsent", smsConsent);
        body.put("emailConsent", emailConsent);
        body.put("phone", phone);
        body.put("email", email);
        return body;
    }

    /** Its inspection expires in 30 days. */
    private void addCar(String plate, UUID customer) {
        addCar(plate, customer, "2027-02-11");
    }

    private void addCar(String plate, UUID customer, String expiresOn) {
        owner = shops.signIn(owner.email(), owner.password());
        api.post("/vehicles")
                .as(owner)
                .json(with(
                        with(with(newVehicle(), "licensePlate", plate), "customerId", customer),
                        "inspectionExpiresOn",
                        expiresOn))
                .send()
                .expect(201);
    }

    private UUID book(UUID customer) {
        return api.post("/appointments")
                .as(owner)
                .json(appointment(customer))
                .send()
                .expect(201)
                .id();
    }

    /** With a car of theirs, made for the first one. */
    private Map<String, Object> appointment(UUID customer) {
        List<UUID> cars = jdbc.sql("SELECT id FROM vehicles WHERE customer_id = ?")
                .param(customer)
                .query(UUID.class)
                .list();
        UUID car = cars.isEmpty() ? shops.addVehicle(owner, customer) : cars.getFirst();
        return with(with(with(Bodies.newAppointment(), "vehicleId", car), "status", "CONFIRMED"), "day", "2027-01-19");
    }
}
