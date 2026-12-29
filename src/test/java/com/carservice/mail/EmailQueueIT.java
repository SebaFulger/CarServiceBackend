package com.carservice.mail;

import static com.carservice.support.Bodies.newEmail;
import static com.carservice.support.Bodies.newShop;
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

        api.post("/auth/register/confirm").json(newShop(token)).send().expect(204);
        assertThat(mailbox.unopened(email)).isEmpty();
        assertThat(log).contains(idOf(email) + " could not be sent: ").doesNotContain(email, token);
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

    @Test
    void sendsAnAddressThreeEmailsAnHourWhoeverAsks() {
        Session owner = shops.registerOwner();
        String email = owner.email();
        clock.advance(Duration.ofHours(1));
        for (int i = 0; i < 3; i++) {
            api.post("/auth/register").json(registration(email)).send().expect(202);
        }
        api.post("/auth/password-reset").json(Map.of("email", email)).send().expect(202);
        assertThat(mailbox.unopened(email)).hasSize(3);
        assertThat(rowsOf(email)).isEqualTo(5);
        for (int i = 0; i < 3; i++) {
            mailbox.next(email);
        }

        // Dropped ones do not count, or someone could keep an address from ever getting its link.
        clock.advance(Duration.ofHours(1));
        shops.askForNewPassword(email);
    }

    @Test
    void forgetsAnEmailADayAfterItWasSent() {
        String sent = newEmail();
        shops.register(sent, TestShops.PASSWORD);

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
