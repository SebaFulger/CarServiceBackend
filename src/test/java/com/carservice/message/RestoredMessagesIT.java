package com.carservice.message;

import static com.carservice.support.Bodies.link;
import static com.carservice.support.Bodies.newVehicle;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.carservice.support.Bodies;
import com.carservice.support.MailServer.Mail;
import com.carservice.support.RunningJar;
import com.carservice.support.Session;
import com.carservice.support.SharedPostgres;
import java.sql.Connection;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

/**
 * A backup, then a day of messages, then the backup again: nobody may be told twice, and nobody at all who has said no in
 * between (ADR 0023).
 */
class RestoredMessagesIT {

    private static final Duration PATIENCE = Duration.ofSeconds(40);
    private static final LocalDate TODAY = LocalDate.now(ZoneId.of("Europe/Bucharest"));

    /** In the middle of the first time for telling somebody. */
    private static final LocalDate EXPIRES = TODAY.plusDays(22);

    private static final Map<String, String> AT_ANY_TIME = Map.of(
            "APP_MESSAGES_FROMHOUR", "0",
            "APP_MESSAGES_TOHOUR", "24",
            "APP_MESSAGES_PLANCRON", "* * * * * *",
            "APP_MESSAGES_SENDCRON", "* * * * * *");

    private final String waiting = Bodies.newEmail();
    private final String told = Bodies.newEmail();
    private final String agreedLater = Bodies.newEmail();
    private final String saidNo = Bodies.newEmail();
    private final String ofTheOther = Bodies.newEmail();

    @Test
    void sendsNothingTwiceAndNothingToWhoeverHasSaidNoAfterTheBackup() throws Exception {
        Session on;
        Session off;
        Session neverSaved;
        UUID carOfTold;
        DriverManagerDataSource restored;
        try (var jar = new RunningJar("messages_before", AT_ANY_TIME)) {
            on = jar.shops().registerOwner();
            jar.shops().tellCustomersAbout(on, "INSPECTION");
            addCar(jar, on, waiting, EXPIRES);
            awaitMail(jar, waiting);
            // Everything is off in the first of these two, and the second has not even a row for it.
            off = jar.shops().registerOwner();
            jar.shops().tellCustomersAbout(off);
            carOfTold = addCar(jar, off, told, EXPIRES);
            UUID withoutConsent = addCustomer(jar, off, agreedLater, false);
            addCar(jar, off, withoutConsent, EXPIRES);
            addCar(jar, off, saidNo, EXPIRES);
            neverSaved = jar.shops().registerOwner();
            addCar(jar, neverSaved, ofTheOther, EXPIRES);
            restored = SharedPostgres.restoreBackupOf("messages_before", "messages_after");
            // As if the backup had been made a moment before this one left.
            JdbcClient.create(restored)
                    .sql("UPDATE customer_messages SET status = 'WAITING', sent_at = NULL, link_hash = NULL")
                    .update();

            jar.shops().tellCustomersAbout(off, "INSPECTION");
            jar.shops().tellCustomersAbout(neverSaved, "INSPECTION");
            agree(jar, off, withoutConsent, agreedLater, 0);
            List.of(told, agreedLater, ofTheOther).forEach(email -> awaitMail(jar, email));
            Mail last = awaitMail(jar, saidNo);
            String token = last.text().substring(last.text().indexOf('#') + 1).strip();
            jar.api().post("/messages/link/stop").json(link(token)).send().expect(204);
            restoreAsTheScriptDoes(jar.jdbc(), restored);
        }

        Map<String, String> onTheBackup = new HashMap<>(AT_ANY_TIME);
        onTheBackup.put("SPRING_DATASOURCE_URL", restored.getUrl());
        try (var jar = new RunningJar("not_used_by_the_restored_one", onTheBackup)) {
            JdbcClient database = JdbcClient.create(restored);
            await().atMost(PATIENCE)
                    .until(() -> database.sql("SELECT count(*) FROM shop_settings WHERE messages_held")
                                    .query(Long.class)
                                    .single()
                            == 0);
            assertThat(database.sql("SELECT DISTINCT status || ' ' || reason FROM customer_messages")
                            .query(String.class)
                            .list())
                    .containsExactly("SKIPPED RESTORED");
            Session owner = jar.shops().signIn(off.email(), off.password());
            assertThat(toCall(jar, owner)).isEqualTo(3);

            // Again as after the backup, and now nobody may hear of it a second time.
            jar.shops().tellCustomersAbout(owner, "INSPECTION");
            Session other = jar.shops().signIn(neverSaved.email(), neverSaved.password());
            jar.shops().tellCustomersAbout(other, "INSPECTION");
            UUID withoutConsent = customerOf(database, agreedLater);
            agree(jar, owner, withoutConsent, agreedLater, 0);
            // Another day is another occasion. Once these have arrived, the jobs have run for both shops.
            jar.api()
                    .put("/vehicles/" + carOfTold)
                    .as(owner)
                    .json(with(Bodies.vehicleChange(0), "inspectionExpiresOn", EXPIRES.plusDays(1)))
                    .send()
                    .expect(200);
            String later = Bodies.newEmail();
            addCar(jar, other, later, EXPIRES);
            Session first = jar.shops().signIn(on.email(), on.password());
            String third = Bodies.newEmail();
            addCar(jar, first, third, EXPIRES);
            List.of(told, later, third).forEach(email -> awaitMail(jar, email));

            assertThat(jar.mailServer().received())
                    .extracting(Mail::recipient)
                    .containsExactlyInAnyOrder(told, later, third);
            assertThat(jar.api()
                            .get("/customers/" + customerOf(database, saidNo))
                            .as(owner)
                            .send()
                            .expect(200)
                            .json()
                            .propertyNames())
                    .contains("messagesStoppedAt")
                    .doesNotContain("emailConsentAt", "smsConsentAt");
        }
    }

    /** The statements that the script has word by word, and in the same order. */
    private static void restoreAsTheScriptDoes(JdbcClient replaced, DataSource restored) throws Exception {
        try (Connection connection = restored.getConnection()) {
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/restore-hold-messages.sql"));
            JdbcClient same = JdbcClient.create(new SingleConnectionDataSource(connection, true));
            same.sql("""
                            CREATE TEMPORARY TABLE carried (id uuid, sms_consent_at timestamptz, email_consent_at timestamptz,
                                marketing_consent_at timestamptz, messages_stopped_at timestamptz, updated_at timestamptz)""").update();
            for (Map<String, Object> row : replaced.sql("""
                            SELECT id, sms_consent_at, email_consent_at, marketing_consent_at, messages_stopped_at, updated_at
                              FROM customers""").query().listOfRows()) {
                same.sql("INSERT INTO carried VALUES (?, ?, ?, ?, ?, ?)")
                        .params(row.values().toArray())
                        .update();
            }
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/restore-taken-back-consents.sql"));
        }
    }

    private static Mail awaitMail(RunningJar jar, String email) {
        await().atMost(PATIENCE)
                .until(() -> jar.mailServer().received().stream()
                        .anyMatch(mail -> mail.recipient().equals(email)));
        return jar.mailServer().received().stream()
                .filter(mail -> mail.recipient().equals(email))
                .findFirst()
                .orElseThrow();
    }

    private static UUID addCustomer(RunningJar jar, Session owner, String email, boolean consent) {
        return jar.api()
                .post("/customers")
                .as(owner)
                .json(with(with(with(Bodies.newCustomer(), "email", email), "phone", null), "emailConsent", consent))
                .send()
                .expect(201)
                .id();
    }

    private static void agree(RunningJar jar, Session owner, UUID customer, String email, int version) {
        jar.api()
                .put("/customers/" + customer)
                .as(owner)
                .json(with(Bodies.customerChange(version), "email", email))
                .send()
                .expect(200);
    }

    private static UUID addCar(RunningJar jar, Session owner, String email, LocalDate expiresOn) {
        return addCar(jar, owner, addCustomer(jar, owner, email, true), expiresOn);
    }

    private static UUID addCar(RunningJar jar, Session owner, UUID customer, LocalDate expiresOn) {
        Map<String, Object> car = with(newVehicle(), "inspectionExpiresOn", expiresOn);
        car.remove("insuranceExpiresOn");
        car.remove("roadTaxExpiresOn");
        return jar.api()
                .post("/vehicles")
                .as(owner)
                .json(with(car, "customerId", customer))
                .send()
                .expect(201)
                .id();
    }

    private static UUID customerOf(JdbcClient database, String email) {
        return database.sql("SELECT id FROM customers WHERE email = ?")
                .param(email)
                .query(UUID.class)
                .single();
    }

    private static int toCall(RunningJar jar, Session owner) {
        return jar.api()
                .get("/reminders?told=false")
                .as(owner)
                .send()
                .expect(200)
                .json()
                .get("totalItems")
                .intValue();
    }
}
