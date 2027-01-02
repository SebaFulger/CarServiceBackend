package com.carservice.mail;

import static com.carservice.support.Bodies.emailConfirmation;
import static com.carservice.support.Bodies.invitation;
import static com.carservice.support.Bodies.link;
import static com.carservice.support.Bodies.newEmail;
import static com.carservice.support.Bodies.newShop;
import static com.carservice.support.Bodies.passwordReset;
import static com.carservice.support.Bodies.registration;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.Bodies;
import com.carservice.support.IntegrationTest;
import com.carservice.support.MailServer;
import com.carservice.support.Mailbox;
import com.carservice.support.Session;
import com.carservice.support.TestClock;
import com.carservice.support.TestShops;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.simple.JdbcClient;

@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class EmailQueueIT {

    @Autowired
    private EmailQueue queue;

    @Autowired
    private EmailJob job;

    @Autowired
    private Postman postman;

    @Autowired
    private MailServer server;

    @Autowired
    private Mailbox mailbox;

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private TestClock clock;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private MeterRegistry metrics;

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    /** The change is saved, and the email comes later. Its first attempts have used up tokens that nobody has seen. */
    @Test
    void sendsLaterWhatTheMailServerDidNotTake(CapturedOutput log) {
        postman.deliver();
        String email = newEmail();
        server.close();
        try {
            api.post("/auth/register").json(registration(email)).send().expect(202);
            postman.deliver();
            clock.advance(Duration.ofMinutes(5));
            postman.deliver();
        } finally {
            server.comeBack();
        }
        assertThat(mailbox.unopened(email)).isEmpty();
        clock.advance(Duration.ofMinutes(10));

        String token = mailbox.nextToken(email);
        UUID id = idOf(email);

        api.post("/auth/register/confirm").json(newShop(token)).send().expect(204);
        assertThat(mailbox.unopened(email)).isEmpty();
        assertThat(log).contains(id + " could not be sent: ").doesNotContain(email, token);
    }

    /** What the alert looks at. Trying again does not start it anew, and what was dropped does not count. */
    @Test
    void saysHowLongTheOldestEmailWaits() {
        forgetWhatOtherTestsLeft();
        assertThat(waiting()).isZero();
        String email = newEmail();
        server.close();
        try {
            api.post("/auth/register").json(registration(email)).send().expect(202);
            clock.advance(Duration.ofMinutes(20));
            postman.deliver();
            assertThat(waiting()).isEqualTo(1_200);
        } finally {
            server.comeBack();
        }

        clock.advance(Duration.ofMinutes(5));
        postman.deliver();

        assertThat(waiting()).isZero();
    }

    /** Anyone can name an address that does not exist, and must not set off the alert with it. */
    @Test
    void triesAnAddressThatIsRefusedForGoodOnlyOnce(CapturedOutput log) {
        forgetWhatOtherTestsLeft();
        String email = newEmail();
        server.refuse(email, "550 5.1.1 <" + email + "> unknown");
        askForShop(email);
        postman.deliver();
        UUID id = idOf(email);

        clock.advance(Duration.ofMinutes(20));
        postman.deliver();

        assertThat(waiting()).isZero();
        assertThat(attemptsOf(id)).isEqualTo(1);
        assertThat(log).containsOnlyOnce(id + " could not be sent: ").doesNotContain(email);
    }

    /** The audit kept the alarm false for 21 hours with one address. As long as others leave, the server works. */
    @ParameterizedTest
    @ValueSource(strings = {"450 4.1.2 Domain not found", "451 4.7.1 greylisted", "550 5.4.4", "550 User unknown"})
    void saysNothingAboutAnAddressWhileOthersLeave(String answer) {
        String refused = newEmail();
        server.refuse(refused, answer);
        assertSaysNothingWhileOthersLeave(refused);
    }

    /** Some servers take every recipient, and something behind them decides once it has the text. */
    @ParameterizedTest
    @ValueSource(strings = {"550 5.1.1 unknown", "451 4.7.1 later"})
    void saysNothingAboutOneThatIsRefusedAfterItsTextWhileOthersLeave(String answer) {
        String refused = newEmail();
        server.refuseText(refused, answer);
        assertSaysNothingWhileOthersLeave(refused);
    }

    private void assertSaysNothingWhileOthersLeave(String refused) {
        forgetWhatOtherTestsLeft();
        askForShop(refused);

        for (int minutes : List.of(5, 25, 270, 600, 360)) {
            postman.deliver();
            clock.advance(Duration.ofMinutes(minutes));
            // The link is used at once, and nothing of this email is left in the queue.
            shops.register(newEmail(), TestShops.PASSWORD);
            assertThat(waiting()).as("after %s minutes more", minutes).isZero();
            assertThat(refused()).as("after %s minutes more", minutes).isZero();
        }
        assertThat(attemptsOf(idOf(refused))).isGreaterThan(5);
    }

    /** Then nobody knows whether it is that email or we. It does not look as if the server were gone. */
    @ParameterizedTest
    @ValueSource(strings = {"450 4.1.2 Domain not found", "550 relay not permitted"})
    void saysHowLongNoAddressIsGoodEnough(String answer) {
        forgetWhatOtherTestsLeft();
        List<String> addresses = List.of(newEmail(), newEmail(), newEmail());
        for (String address : addresses) {
            server.refuse(address, answer);
            askForShop(address);
            postman.deliver();
            clock.advance(Duration.ofMinutes(10));
        }

        assertThat(waiting()).isZero();
        assertThat(refused()).isEqualTo(1_800);

        // Somebody has repaired it. The first one that is taken says so for all from before.
        server.takeAgain(addresses.getLast());
        clock.advance(Duration.ofMinutes(5));
        postman.deliver();
        assertThat(mailbox.unopened(addresses.getLast())).hasSize(1);
        assertThat(refused()).isZero();
    }

    /** Every other email would hear the same, so it is as if nobody were there. */
    @Test
    void noticesAServerThatIsClosingDown() {
        forgetWhatOtherTestsLeft();
        for (String email : List.of(newEmail(), newEmail())) {
            server.refuse(email, "421 4.3.2 shutting down");
            askForShop(email);
            postman.deliver();
            clock.advance(Duration.ofMinutes(10));
        }

        assertThat(waiting()).isEqualTo(1_200);
        assertThat(refused()).isZero();
    }

    /** One that was refused before says nothing about the server, and the next one does. */
    @Test
    void noticesThatTheServerIsGoneWhateverWasRefusedBefore() {
        forgetWhatOtherTestsLeft();
        String refused = newEmail();
        server.refuse(refused, "450 4.1.2 Domain not found");
        askForShop(refused);
        postman.deliver();
        clock.advance(Duration.ofHours(1));
        server.close();
        try {
            askForShop(newEmail());
            clock.advance(Duration.ofMinutes(20));
            postman.deliver();

            assertThat(waiting()).isEqualTo(1_200);
            assertThat(refused()).isEqualTo(4_800);
        } finally {
            server.comeBack();
        }
    }

    /** As with those that arrive: three in an hour, and then it is open again for whoever has a mailbox by then. */
    @Test
    void countsARefusedEmailTowardsTheLimitForAnHour() {
        String email = newEmail();
        server.refuse(email, "550 5.1.1 unknown");
        for (int i = 0; i < 5; i++) {
            askForShop(email);
            postman.deliver();
        }
        assertThat(jdbc.sql("SELECT sum(attempts) FROM outgoing_emails WHERE recipient = ?")
                        .param(email)
                        .query(Integer.class)
                        .single())
                .isEqualTo(3);

        server.takeAgain(email);
        clock.advance(Duration.ofHours(1));
        shops.askForShop(email);
    }

    /** A wrong setting of ours must lose nothing. */
    @Test
    void keepsAnEmailWhileTheServerRefusesUs() {
        String email = newEmail();
        server.refuse(email, "554 5.7.1 <" + email + ">: Relay access denied");
        askForShop(email);
        postman.deliver();
        assertThat(mailbox.unopened(email)).isEmpty();

        server.takeAgain(email);
        clock.advance(Duration.ofMinutes(5));

        assertThat(mailbox.unopened(email)).hasSize(1);
    }

    @Test
    void waitsLongerEachTimeAndGivesUpAfterADay(CapturedOutput log) {
        postman.deliver();
        String email = newEmail();
        Session owner = shops.registerOwner();
        server.close();
        try {
            queue.add(EmailKind.EMAIL_CHANGED, email, owner.shopId(), owner.userId());
            UUID id = idOf(email);
            Duration waited = Duration.ZERO;
            for (int minutes : List.of(5, 10, 20, 40, 80, 160, 320, 640)) {
                postman.deliver();
                clock.advance(Duration.ofMinutes(minutes).minusSeconds(30));
                int attempts = attemptsOf(id);
                postman.deliver();
                assertThat(attemptsOf(id)).as("too early after " + waited).isEqualTo(attempts);
                clock.advance(Duration.ofSeconds(30));
                waited = waited.plusMinutes(minutes);
            }
            postman.deliver();

            assertThat(waited).isBetween(Duration.ofHours(21), Duration.ofHours(24));
            assertThat(jdbc.sql("SELECT count(*) FROM outgoing_emails WHERE id = ?")
                            .param(id)
                            .query(Long.class)
                            .single())
                    .isZero();
            assertThat(log).containsOnlyOnce("Gave up email " + id).doesNotContain(email);
        } finally {
            server.comeBack();
        }
    }

    @Test
    void givesEachEmailToOneOfTwoWorkers() throws Exception {
        postman.deliver();
        Session owner = shops.registerOwner();
        List<String> recipients = Stream.generate(Bodies::newEmail).limit(60).toList();
        recipients.forEach(email -> queue.add(EmailKind.EMAIL_CHANGED, email, owner.shopId(), owner.userId()));

        try (var workers = Executors.newFixedThreadPool(2)) {
            Callable<Void> work = () -> {
                for (int batch = 0; batch < 6; batch++) {
                    job.sendDue();
                }
                return null;
            };
            for (var done : workers.invokeAll(List.of(work, work))) {
                done.get();
            }
        }

        assertThat(server.received())
                .filteredOn(mail -> recipients.contains(mail.recipient()))
                .extracting(MailServer.Mail::recipient)
                .containsExactlyInAnyOrderElementsOf(recipients);
    }

    /** A stranger asks too, and must not be able to stop what the owner of the address asks for. */
    @Test
    void countsEachKindOfEmailOnItsOwn() {
        String registered = shops.registerOwner().email();
        clock.advance(Duration.ofHours(1));
        for (int i = 0; i < 4; i++) {
            askForShop(registered);
        }
        assertThat(mailbox.unopened(registered)).hasSize(3);
        for (int i = 0; i < 3; i++) {
            mailbox.next(registered);
        }
        shops.askForNewPassword(registered);

        String unknown = newEmail();
        for (int i = 0; i < 4; i++) {
            askForNewPassword(unknown);
        }
        shops.askForShop(unknown);
    }

    @Test
    void dropsAnEmailOnlyWhileThreeOthersHaveLinksThatWork() {
        String email = newEmail();
        for (int i = 0; i < 5; i++) {
            askForShop(email);
        }
        List<String> tokens =
                Stream.generate(() -> mailbox.nextToken(email)).limit(3).toList();
        assertThat(mailbox.unopened(email)).isEmpty();
        assertThat(rowsOf(email)).isEqualTo(5);
        assertThat(tokens)
                .allSatisfy(token -> api.post("/auth/register/lookup")
                        .json(link(token))
                        .send()
                        .expect(200));

        // Dropped ones do not count, or someone could keep an address from ever getting its link.
        clock.advance(Duration.ofHours(1));
        shops.askForShop(email);

        String owner = shops.registerOwner().email();
        for (int i = 0; i < 4; i++) {
            askForNewPassword(owner);
        }
        mailbox.nextToken(owner);
        mailbox.nextToken(owner);
        api.post("/auth/password-reset/confirm")
                .json(passwordReset(mailbox.nextToken(owner)))
                .send()
                .expect(204);
    }

    /** It warns about a stolen account, so nobody may be able to hold it back. */
    @Test
    void tellsTheOldAddressAfterAnyNumberOfOtherEmailsAndInASuspendedShop() {
        Session owner = shops.registerOwner();
        String change = shops.askForNewEmail(owner, newEmail());
        for (int i = 0; i < 3; i++) {
            askForShop(owner.email());
            askForNewPassword(owner.email());
        }
        for (Session elsewhere : List.of(shops.registerOwner(), shops.registerOwner())) {
            api.post("/invitations")
                    .as(elsewhere)
                    .json(invitation(owner.email()))
                    .send()
                    .expect(201);
            api.post("/invitations")
                    .as(elsewhere)
                    .json(invitation(owner.email()))
                    .send()
                    .expect(201);
        }
        assertThat(rowsOf(owner.email())).isEqualTo(10);
        jdbc.sql("UPDATE shops SET status = 'SUSPENDED' WHERE id = ?")
                .param(owner.shopId())
                .update();

        api.post("/auth/email-change/confirm")
                .json(emailConfirmation(change, owner.password()))
                .send()
                .expect(204);

        assertThat(mailbox.unopened(owner.email()))
                .extracting(MailServer.Mail::subject)
                .contains("Adresa contului tău CarService s-a schimbat");
    }

    @Test
    void forgetsAnEmailADayAfterItWasSent() {
        String sent = newEmail();
        shops.askForShop(sent);

        clock.advance(Duration.ofHours(23));
        job.deleteClosed();
        assertThat(rowsOf(sent)).isEqualTo(1);

        clock.advance(Duration.ofHours(2));
        String waiting = newEmail();
        api.post("/auth/register").json(registration(waiting)).send().expect(202);
        job.deleteClosed();
        assertThat(rowsOf(sent)).isZero();
        assertThat(rowsOf(waiting)).isEqualTo(1);
    }

    /** No text and no link: a copy of the database must not open anything. */
    @Test
    void keepsNoTokenInTheDatabase() {
        Session owner = shops.registerOwner();
        List<String> tokens = List.of(
                shops.askForShop(newEmail()),
                shops.askForNewPassword(owner.email()),
                shops.askForNewEmail(owner, newEmail()),
                shops.invite(owner, newEmail(), "MECHANIC"));

        for (String table : List.of("registrations", "account_links", "invitations", "outgoing_emails", "audit_log")) {
            List<String> rows = jdbc.sql("SELECT to_jsonb(t)::text FROM " + table + " t")
                    .query(String.class)
                    .list();
            assertThat(rows).isNotEmpty().allSatisfy(row -> assertThat(row).doesNotContain(tokens));
        }
    }

    /** Some are tried again later, and the clock of some was ahead. */
    private void forgetWhatOtherTestsLeft() {
        jdbc.sql("DELETE FROM outgoing_emails WHERE sent_at IS NULL").update();
        jdbc.sql("UPDATE mail_server SET accepted_at = NULL").update();
    }

    private double refused() {
        return metrics.get("carservice.emails.refused").gauge().value();
    }

    private double waiting() {
        return metrics.get("carservice.emails.waiting").gauge().value();
    }

    private void askForShop(String email) {
        api.post("/auth/register").json(registration(email)).send().expect(202);
    }

    private void askForNewPassword(String email) {
        api.post("/auth/password-reset").json(Map.of("email", email)).send().expect(202);
    }

    private UUID idOf(String recipient) {
        return jdbc.sql("SELECT id FROM outgoing_emails WHERE recipient = ?")
                .param(recipient)
                .query(UUID.class)
                .single();
    }

    private int attemptsOf(UUID id) {
        return jdbc.sql("SELECT attempts FROM outgoing_emails WHERE id = ?")
                .param(id)
                .query(Integer.class)
                .single();
    }

    private long rowsOf(String recipient) {
        return jdbc.sql("SELECT count(*) FROM outgoing_emails WHERE recipient = ?")
                .param(recipient)
                .query(Long.class)
                .single();
    }
}
