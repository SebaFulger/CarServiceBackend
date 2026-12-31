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
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The jar that ships dies after the mail server has a message, and before anybody could note that. */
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
            addCar(jar, owner, email);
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
            addCar(next, next.shops().signIn(owner.email(), owner.password()), later);
            await().atMost(PATIENCE)
                    .until(() -> next.mailServer().received().stream()
                            .map(Mail::recipient)
                            .anyMatch(later::equals));

            assertThat(next.mailServer().received()).extracting(Mail::recipient).doesNotContain(email);
            assertThat(stateOf(database, email)).isEqualTo("UNKNOWN");
        }
    }

    /** With an inspection that ends in the middle of the first time for telling somebody. */
    private static void addCar(RunningJar jar, Session owner, String email) {
        LocalDate day = LocalDate.now(ZoneId.of("Europe/Bucharest")).plusDays(22);
        jar.api()
                .post("/vehicles")
                .as(owner)
                .json(with(
                        with(newVehicle(), "customerId", jar.shops().addCustomerWithEmail(owner, email)),
                        "inspectionExpiresOn",
                        day))
                .send()
                .expect(201);
    }

    private static String stateOf(DataSource database, String email) {
        return JdbcClient.create(database)
                .sql("SELECT status FROM customer_messages WHERE recipient = ?")
                .param(email)
                .query(String.class)
                .single();
    }
}
