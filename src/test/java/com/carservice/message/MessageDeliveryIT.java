package com.carservice.message;

import static com.carservice.support.Bodies.newVehicle;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.common.Delivery;
import com.carservice.feature.Feature;
import com.carservice.feature.FeatureSwitches;
import com.carservice.mail.Mailers;
import com.carservice.shop.ShopRepository;
import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.Bodies;
import com.carservice.support.IntegrationTest;
import com.carservice.support.MailServer;
import com.carservice.support.Mailbox;
import com.carservice.support.RowQueue;
import com.carservice.support.Session;
import com.carservice.support.SilentServer;
import com.carservice.support.TestClock;
import com.carservice.support.TestShops;
import com.carservice.tenancy.TenantScope;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Once at most, whatever happens to us or to the mail server (ADR 0023). It is Tuesday, 12 January 2027, 10:00. */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class MessageDeliveryIT {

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
    private ShopRepository shopRows;

    @Autowired
    private RowQueue rowQueue;

    @Autowired
    private MailServer server;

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
    private UUID ana;
    private UUID car;

    @BeforeEach
    void openAShopWithSomethingToSay() {
        clock.moveTo(Instant.parse("2027-01-12T08:00:00Z"));
        // What other tests have left behind.
        jdbc.sql("DELETE FROM customer_messages WHERE status = 'WAITING'").update();
        owner = shops.registerOwner();
        shops.tellCustomersAbout(owner, "INSPECTION", "APPOINTMENT");
        email = Bodies.newEmail();
        ana = shops.addCustomerWithEmail(owner, email);
        car = addCar(ana);
    }

    @AfterEach
    void resetClock() {
        clock.reset();
        switches.change(Feature.CUSTOMER_MESSAGES, true, "Gata", UUID.randomUUID());
    }

    @Test
    void triesAgainWhileTheServerCannotBeReached(CapturedOutput log) {
        server.close();
        try {
            messenger.planAndSend(owner.shopId());
            assertThat(state()).isEqualTo("WAITING 1");
            clock.moveTo(Instant.parse("2027-01-12T08:04:00Z"));
            messenger.send();
            assertThat(state()).isEqualTo("WAITING 1");
            clock.moveTo(Instant.parse("2027-01-12T08:06:00Z"));
            messenger.send();
            assertThat(state()).isEqualTo("WAITING 2");
        } finally {
            server.comeBack();
        }
        clock.moveTo(Instant.parse("2027-01-12T08:17:00Z"));
        messenger.send();

        assertThat(mailbox.unopened(email)).hasSize(1);
        assertThat(state()).isEqualTo("SENT 3");
        assertThat(log).contains("REFUSED_FOR_NOW").doesNotContain(email, "CJ12STF", "0700 000", "/m#");
    }

    @Test
    void givesUpAfterADay() {
        server.close();
        try {
            messenger.planAndSend(owner.shopId());
            for (int quarters = 0; quarters < 4 * 30; quarters++) {
                clock.advance(Duration.ofMinutes(15));
                messenger.send();
            }
        } finally {
            server.comeBack();
        }
        messenger.send();

        assertThat(mailbox.unopened(email)).isEmpty();
        // At 10:00, then 5, 10, 20, 40, 80, 160 and 320 minutes later, give or take the quarters. Then the day is over.
        assertThat(state()).startsWith("FAILED GAVE_UP ");
    }

    /** It begins at 10:08. The next try would be at 10:10. */
    @Test
    void doesNotTryAgainOnceTheAppointmentHasBegun() {
        api.post("/appointments")
                .as(owner)
                .json(with(with(confirmed("2027-01-12"), "startTime", "10:08"), "endTime", "11:00"))
                .send()
                .expect(201);
        server.refuse(email, "450 4.2.0 greylisted");
        clock.moveTo(Instant.parse("2027-01-12T08:05:30Z"));
        messenger.send();

        assertThat(state()).isEqualTo("FAILED GAVE_UP 1");
        server.takeAgain(email);
    }

    /** Of a run that had begun before. What waits may not be dropped, because it leaves once messages are on again. */
    @Test
    void leavesAMessageWaitingThatItFindsWhileMessagesAreSwitchedOff() {
        messenger.planFor(owner.shopId());
        List<DueMessage> due = queue.findDue();
        switches.change(Feature.CUSTOMER_MESSAGES, false, "Furnizorul are probleme", UUID.randomUUID());

        assertThat(due)
                .filteredOn(message -> message.shopId().equals(owner.shopId()))
                .singleElement()
                .satisfies(message -> assertThat(TenantScope.inShop(
                                message.shopId(),
                                () -> outbox.take(
                                        message.shopId(), message.id(), new SendingRun(Map.of(), queue.smsRoom()))))
                        .isEmpty());
        assertThat(state()).isEqualTo("WAITING 0");

        switches.change(Feature.CUSTOMER_MESSAGES, true, "S-a reparat", UUID.randomUUID());
        messenger.send();
        assertThat(state()).isEqualTo("SENT 1");
    }

    @ParameterizedTest
    @ValueSource(strings = {"450 4.2.0 greylisted", "550 5.7.1 your network is on a blocklist"})
    void triesAgainWhenTheServerSaysNoToUs(String answer) {
        server.refuse(email, answer);
        messenger.planAndSend(owner.shopId());
        assertThat(state()).isEqualTo("WAITING 1");

        server.takeAgain(email);
        clock.advance(Duration.ofMinutes(6));
        messenger.send();
        assertThat(state()).isEqualTo("SENT 2");
    }

    @Test
    void neverWritesAgainToAnAddressThatWasRefusedUntilSomebodyChangesIt(CapturedOutput log) {
        server.refuse(email, "550 5.1.1 <" + email + "> unknown");
        messenger.planAndSend(owner.shopId());
        assertThat(state()).isEqualTo("FAILED ADDRESS_REFUSED 1");
        server.takeAgain(email);

        clock.moveTo(Instant.parse("2027-02-04T08:00:00Z"));
        owner = shops.signIn(owner.email(), owner.password());
        messenger.planAndSend(owner.shopId());
        book("2027-02-10");
        assertThat(state()).isEqualTo("FAILED ADDRESS_REFUSED 1");

        String corrected = Bodies.newEmail();
        api.put("/customers/" + ana)
                .as(owner)
                .json(with(with(Bodies.customerChange(0), "email", corrected), "smsConsent", false))
                .send()
                .expect(200);
        messenger.planAndSend(owner.shopId());
        assertThat(mailbox.unopened(corrected)).hasSize(1);
        assertThat(log).doesNotContain(email);
    }

    /** Both were planned before anybody knew. */
    @Test
    void doesNotTryTheSecondMessageToAnAddressThatHasRefusedTheFirst() {
        addCar(ana);
        server.refuse(email, "550 5.1.1 unknown");
        messenger.planAndSend(owner.shopId());

        assertThat(jdbc.sql("""
                                SELECT concat_ws(' ', status, reason, attempts) FROM customer_messages
                                 WHERE shop_id = ? ORDER BY 1""").param(owner.shopId()).query(String.class).list())
                .containsExactly("FAILED ADDRESS_REFUSED 0", "FAILED ADDRESS_REFUSED 1");
    }

    /** The connection is there, and then nothing more comes from the other side. */
    @Test
    void leavesAMessageAloneAfterAServerThatNeverAnswers() {
        messenger.planFor(owner.shopId());
        try (var silent = new SilentServer()) {
            jobWith(silent.port()).sendDue();
        }

        assertNeverSentAgain();
    }

    @Test
    void leavesAMessageAloneThatTheServerHasTakenWithoutSayingSo() {
        messenger.planFor(owner.shopId());
        try (var other = new MailServer()) {
            other.keepSilentAbout(email);
            jobWith(other.port()).sendDue();
            assertThat(other.received()).hasSize(1);
        }

        assertNeverSentAgain();
    }

    /** Whatever ends the process after the message was taken. KilledMessageIT does it with a real one. */
    @Test
    void neverSendsWhatWasTakenAndNotNoted() {
        messenger.planFor(owner.shopId());
        assertThat(take()).isNotNull();

        assertNeverSentAgain();
    }

    /** Or a server that hangs would cost every customer of the morning their message. */
    @Test
    void pausesAfterAMessageWithoutAnAnswer() {
        addCar(shops.addCustomerWithEmail(owner, Bodies.newEmail()));
        addCar(shops.addCustomerWithEmail(owner, Bodies.newEmail()));
        messenger.planFor(owner.shopId());
        try (var silent = new SilentServer()) {
            MessageJob hanging = jobWith(silent.port());
            hanging.sendDue();
            hanging.sendDue();
            assertThat(count("UNKNOWN")).isOne();
            clock.advance(Duration.ofMinutes(5));
            hanging.sendDue();
            assertThat(count("UNKNOWN")).isEqualTo(2);
        }
        assertThat(count("WAITING")).isOne();
    }

    @Test
    void plansAndSendsEachMessageOnceWithTwoInstances() throws Exception {
        List<String> emails = Stream.generate(Bodies::newEmail).limit(20).toList();
        emails.forEach(address -> addCar(shops.addCustomerWithEmail(owner, address)));

        try (var instances = Executors.newFixedThreadPool(2)) {
            Callable<Void> instance = () -> {
                for (int run = 0; run < 5; run++) {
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

        assertThat(count("SENT")).isEqualTo(21);
        for (String address : emails) {
            assertThat(mailbox.unopened(address)).as(address).hasSize(1);
        }
    }

    /** A colleague moved it while the message with the old time was on its way, and the server said no to that one. */
    @Test
    void replacesARefusedNoticeWithTheNewerOne() {
        UUID visit = book("2027-01-19");
        clock.advance(Duration.ofMinutes(6));
        OutgoingMessage onItsWay = take();
        api.put("/appointments/" + visit)
                .as(owner)
                .json(with(with(confirmed("2027-01-20"), "startTime", "10:30"), "version", 0))
                .send()
                .expect(200);

        settle(onItsWay, Delivery.REFUSED_FOR_NOW);
        clock.advance(Duration.ofMinutes(6));
        messenger.send();

        assertThat(mailbox.unopened(email))
                .extracting(MailServer.Mail::subject)
                .singleElement()
                .asString()
                .startsWith("Te așteptăm miercuri 20.01.2027 la 10:30");
        assertThat(count("SENT")).isOne();
        assertThat(count("SKIPPED")).isOne();
    }

    /** The answer comes after they are gone, and must not bring anything of theirs back. */
    @ParameterizedTest
    @ValueSource(strings = {"ACCEPTED", "REFUSED_FOR_NOW", "REFUSED_FOR_GOOD"})
    void forgetsWhomItWasForIfTheyAreErasedWhileItIsOnItsWay(Delivery answer) {
        messenger.planFor(owner.shopId());
        OutgoingMessage onItsWay = take();
        shops.eraseCustomer(owner, ana);

        settle(onItsWay, answer);
        clock.advance(Duration.ofHours(1));
        messenger.planAndSend(owner.shopId());

        assertThat(mailbox.unopened(email)).isEmpty();
        assertThat(count("WAITING")).isZero();
        assertThat(jdbc.sql(
                                "SELECT num_nonnulls(customer_id, recipient, link_hash) FROM customer_messages WHERE shop_id = ?")
                        .param(owner.shopId())
                        .query(Integer.class)
                        .single())
                .isZero();
    }

    /**
     * The erasure has emptied the messages and stops at a share link, before it deletes the appointments. Then the server says
     * no, and the appointment has to forget what was announced.
     */
    @Test
    void takesBackANoticeWhileItsCustomerIsBeingErased() {
        book("2027-01-19");
        clock.advance(Duration.ofMinutes(6));
        OutgoingMessage onItsWay = take();

        meetAnErasure(() -> settle(onItsWay, Delivery.REFUSED_FOR_NOW));

        assertThat(state()).isEqualTo("FAILED GAVE_UP 1");
    }

    /** The planning after a restore writes to the same appointment, and to messages that name the customer. */
    @Test
    void plansAfterARestoreWhileACustomerIsBeingErased() {
        book("2027-01-19");
        jdbc.sql("UPDATE customer_messages SET status = 'SKIPPED', reason = 'RESTORED' WHERE shop_id = ?")
                .param(owner.shopId())
                .update();
        jdbc.sql("UPDATE shop_settings SET messages_held = true WHERE shop_id = ?")
                .param(owner.shopId())
                .update();

        meetAnErasure(() -> messenger.planFor(owner.shopId()));

        assertThat(state()).isEqualTo("SKIPPED RESTORED 0");
        assertThat(jdbc.sql("SELECT messages_held FROM shop_settings WHERE shop_id = ?")
                        .param(owner.shopId())
                        .query(Boolean.class)
                        .single())
                .isFalse();
    }

    /** For the alerts: it has to go on rising when nothing is sent any more. */
    @Test
    void saysHowLongTheOldestMessageCouldHaveLeft() {
        assertThat(waiting()).isZero();
        clock.moveTo(Instant.parse("2027-01-12T07:00:00Z"));
        messenger.planFor(owner.shopId());
        assertThat(waiting()).isZero();

        clock.moveTo(Instant.parse("2027-01-12T08:20:00Z"));
        assertThat(waiting()).isBetween(1200.0, 1210.0);
        server.close();
        try {
            messenger.send();
        } finally {
            server.comeBack();
        }
        // Tried and refused. It is due again only in five minutes, and still waits since ten.
        clock.moveTo(Instant.parse("2027-01-12T08:21:00Z"));
        assertThat(waiting()).isBetween(1260.0, 1270.0);
        clock.moveTo(Instant.parse("2027-01-12T19:00:00Z"));
        assertThat(waiting()).isZero();

        clock.moveTo(Instant.parse("2027-01-13T08:01:00Z"));
        assertThat(waiting()).isBetween(60.0, 70.0);
        messenger.send();
        assertThat(waiting()).isZero();
    }

    /** Nothing is wrong when it waits for tomorrow, also if the server has refused it once. */
    @Test
    void doesNotCountWhatTheShopHasNoRoomForToday() {
        server.refuse(email, "450 4.2.0 greylisted");
        messenger.planAndSend(owner.shopId());
        server.takeAgain(email);
        jdbc.sql("""
                        INSERT INTO customer_messages (id, shop_id, kind, channel, status, due_at, expires_at, attempts, parts,
                                                       created_at)
                        SELECT gen_random_uuid(), ?, 'INSPECTION', 'EMAIL', 'SENT', timestamptz '2027-01-12T08:00:00Z', now(), 1, 0,
                               timestamptz '2027-01-12T07:00:00Z'
                          FROM generate_series(1, 30)""").param(owner.shopId()).update();
        clock.advance(Duration.ofMinutes(6));
        assertThat(waiting()).isGreaterThan(300);

        messenger.send();

        assertThat(count("WAITING")).isOne();
        assertThat(waiting()).isZero();
        clock.moveTo(Instant.parse("2027-01-13T08:00:00Z"));
        messenger.send();
        assertThat(mailbox.unopened(email)).hasSize(1);
    }

    @Test
    void countsTheAnswersOfTheServer() {
        for (String channel : List.of("EMAIL", "SMS")) {
            for (String outcome : List.of("accepted", "refused", "unknown")) {
                assertThat(answers(channel, outcome)).as(channel + outcome).isNotNegative();
            }
        }
        double accepted = answers("EMAIL", "accepted");
        double refused = answers("EMAIL", "refused");
        server.refuse(email, "450 4.2.0 greylisted");
        messenger.planAndSend(owner.shopId());
        assertThat(answers("EMAIL", "refused")).isEqualTo(refused + 1);
        server.takeAgain(email);
        clock.advance(Duration.ofMinutes(6));
        messenger.send();
        assertThat(answers("EMAIL", "accepted")).isEqualTo(accepted + 1);
    }

    /** Whatever the other one does, it comes when the erasure is between the messages and the appointments. */
    private void meetAnErasure(Runnable other) {
        shops.share(owner, car);
        UUID link = jdbc.sql("SELECT id FROM share_links WHERE vehicle_id = ?")
                .param(car)
                .query(UUID.class)
                .single();

        List<Supplier<ApiResponse>> inOrder = List.of(
                () -> api.post("/customers/" + ana + "/erasure")
                        .as(owner)
                        .json(Bodies.erasure(owner.password()))
                        .send(),
                () -> {
                    other.run();
                    return null;
                });

        rowQueue.at("share_links", link, inOrder).getFirst().expect(204);
    }

    private double waiting() {
        return metrics.get("carservice.messages.waiting").gauge().value();
    }

    private double answers(String channel, String outcome) {
        return metrics.get("carservice.messages")
                .tags("channel", channel, "outcome", outcome)
                .counter()
                .count();
    }

    /** Not on this day and not on the next, however often anybody asks. */
    private void assertNeverSentAgain() {
        assertThat(state()).isEqualTo("UNKNOWN 1");
        for (String time : List.of("2027-01-12T08:30:00Z", "2027-01-12T15:00:00Z", "2027-01-13T08:00:00Z")) {
            clock.moveTo(Instant.parse(time));
            messenger.planAndSend(owner.shopId());
        }
        assertThat(state()).isEqualTo("UNKNOWN 1");
        assertThat(mailbox.unopened(email)).isEmpty();
    }

    /** Another instance, whose mail server is this one. */
    private MessageJob jobWith(int port) {
        return new MessageJob(
                planner, queue, outbox, Mailers.to(port), Optional.empty(), numbers, shopRows, switches, clock);
    }

    /** The one message of the shop that is due, as the job does it. */
    private OutgoingMessage take() {
        DueMessage due = queue.findDue().stream()
                .filter(message -> message.shopId().equals(owner.shopId()))
                .findFirst()
                .orElseThrow();
        return TenantScope.inShop(
                        due.shopId(),
                        () -> outbox.take(
                                due.shopId(), due.id(), new SendingRun(Map.of(), new SmsRoom(1000, Instant.EPOCH))))
                .orElseThrow();
    }

    private void settle(OutgoingMessage message, Delivery answer) {
        TenantScope.inShop(message.shopId(), () -> outbox.settle(message, answer));
    }

    private UUID book(String day) {
        return api.post("/appointments")
                .as(owner)
                .json(confirmed(day))
                .send()
                .expect(201)
                .id();
    }

    private Map<String, Object> confirmed(String day) {
        return with(with(with(Bodies.newAppointment(), "vehicleId", car), "status", "CONFIRMED"), "day", day);
    }

    /** Its inspection expires in 30 days. */
    private UUID addCar(UUID customer) {
        return api.post("/vehicles")
                .as(owner)
                .json(with(with(newVehicle(), "customerId", customer), "inspectionExpiresOn", "2027-02-11"))
                .send()
                .expect(201)
                .id();
    }

    private String state() {
        return jdbc.sql("SELECT concat_ws(' ', status, reason, attempts) FROM customer_messages WHERE shop_id = ?")
                .param(owner.shopId())
                .query(String.class)
                .single();
    }

    private long count(String status) {
        return jdbc.sql("SELECT count(*) FROM customer_messages WHERE shop_id = ? AND status = ?")
                .params(owner.shopId(), status)
                .query(Long.class)
                .single();
    }
}
