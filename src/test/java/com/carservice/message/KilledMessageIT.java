package com.carservice.message;

import static com.carservice.support.Bodies.newVehicle;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.carservice.support.Bodies;
import com.carservice.support.MailServer.Mail;
import com.carservice.support.RunningJar;
import com.carservice.support.Session;
import com.carservice.support.SharedPostgres;
import com.carservice.support.SmsServer;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The jar that ships dies after a provider has a message, and before anybody could note that. */
class KilledMessageIT {

    private static final Duration PATIENCE = Duration.ofSeconds(30);

    @Test
    void neverSendsAMessageAgainWhoseAnswerWasLostWithTheProcess() throws Exception {
        var database = SharedPostgres.createDatabase("killed_message");
        Map<String, String> variables = new HashMap<>(Map.of(
                "SPRING_DATASOURCE_URL", database.getUrl(),
                "APP_MESSAGES_FROMHOUR", "0",
                "APP_MESSAGES_TOHOUR", "24",
                "APP_MESSAGES_PLANCRON", "* * * * * *",
                "APP_MESSAGES_SENDCRON", "* * * * * *"));
        String email = Bodies.newEmail();
        Session owner;
        try (var jar = new RunningJar("not_used_by_the_killed_one", variables)) {
            jar.mailServer().keepSilentAbout(email);
            owner = jar.shops().registerOwner();
            jar.shops().tellCustomersAbout(owner, "INSPECTION");
            addCar(jar, owner, jar.shops().addCustomerWithEmail(owner, email));
            await().atMost(PATIENCE)
                    .until(() -> jar.mailServer().received().stream()
                            .map(Mail::recipient)
                            .anyMatch(email::equals));

            jar.kill();
        }
        assertThat(stateOf(database, email)).isEqualTo("UNKNOWN");

        try (var next = new RunningJar("not_used_by_the_next_one", variables)) {
            // Once this one has arrived, the jobs have run.
            String later = Bodies.newEmail();
            Session again = next.shops().signIn(owner.email(), owner.password());
            addCar(next, again, next.shops().addCustomerWithEmail(again, later));
            await().atMost(PATIENCE)
                    .until(() -> next.mailServer().received().stream()
                            .map(Mail::recipient)
                            .anyMatch(later::equals));

            assertThat(next.mailServer().received()).extracting(Mail::recipient).doesNotContain(email);
            assertThat(stateOf(database, email)).isEqualTo("UNKNOWN");
        }
    }

    /** Neither by SMS nor by the email that they have agreed to as well. */
    @Test
    void neverSendsAnSmsAgainWhoseAnswerWasLostWithTheProcess() throws Exception {
        var database = SharedPostgres.createDatabase("killed_sms");
        String phone = Bodies.newPhone();
        String email = Bodies.newEmail();
        try (var provider = new SmsServer()) {
            provider.reactTo("4" + phone, provider.hanging());
            Map<String, String> variables = new HashMap<>(Map.of(
                    "SPRING_DATASOURCE_URL", database.getUrl(),
                    "APP_MESSAGES_FROMHOUR", "0",
                    "APP_MESSAGES_TOHOUR", "24",
                    "APP_MESSAGES_PLANCRON", "* * * * * *",
                    "APP_MESSAGES_SENDCRON", "* * * * * *",
                    "APP_SMS_PROVIDER", "smsapi",
                    "APP_SMS_TOKEN", "sms-token-of-the-tests",
                    "APP_SMS_SENDER", "CarService",
                    "APP_SMS_URL", provider.url()));
            Session owner;
            try (var jar = new RunningJar("not_used_by_the_killed_sms", variables)) {
                owner = jar.shops().registerOwner();
                jar.shops().tellCustomersAbout(owner, "INSPECTION");
                addCar(jar, owner, addCustomerWithPhone(jar, owner, phone, email));
                await().atMost(PATIENCE)
                        .until(() -> !provider.receivedFor("4" + phone).isEmpty());

                jar.kill();
            }
            assertThat(stateOf(database, "+4" + phone)).isEqualTo("UNKNOWN");

            try (var next = new RunningJar("not_used_after_the_killed_sms", variables)) {
                String later = Bodies.newPhone();
                Session again = next.shops().signIn(owner.email(), owner.password());
                addCar(next, again, addCustomerWithPhone(next, again, later, Bodies.newEmail()));
                await().atMost(PATIENCE)
                        .until(() -> !provider.receivedFor("4" + later).isEmpty());

                assertThat(provider.receivedFor("4" + phone)).hasSize(1);
                assertThat(next.mailServer().received())
                        .extracting(Mail::recipient)
                        .doesNotContain(email);
                assertThat(stateOf(database, "+4" + phone)).isEqualTo("UNKNOWN");
            }
        }
    }

    /** Who would rather have an SMS, and has agreed to both. */
    private static UUID addCustomerWithPhone(RunningJar jar, Session owner, String phone, String email) {
        return jar.api()
                .post("/customers")
                .as(owner)
                .json(with(with(Bodies.newCustomer(), "phone", phone), "email", email))
                .send()
                .expect(201)
                .id();
    }

    /** With an inspection that ends in the middle of the first time for telling somebody. */
    private static void addCar(RunningJar jar, Session owner, UUID customer) {
        LocalDate day = LocalDate.now(ZoneId.of("Europe/Bucharest")).plusDays(22);
        jar.api()
                .post("/vehicles")
                .as(owner)
                .json(with(with(newVehicle(), "customerId", customer), "inspectionExpiresOn", day))
                .send()
                .expect(201);
    }

    private static String stateOf(DataSource database, String recipient) {
        return JdbcClient.create(database)
                .sql("SELECT status FROM customer_messages WHERE recipient = ?")
                .param(recipient)
                .query(String.class)
                .single();
    }
}
