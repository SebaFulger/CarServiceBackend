package com.carservice.erasure;

import static com.carservice.support.Bodies.accountDeletion;
import static com.carservice.support.Bodies.closure;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.carservice.support.RunningJar;
import com.carservice.support.Session;
import com.carservice.support.SharedPostgres;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** A backup from before an erasure, restored after it. The second jar starts on it as the API does in restore.sh. */
class RestoreIT {

    private static final Duration PATIENCE = Duration.ofSeconds(30);
    private static final Map<String, String> EVERY_SECOND = Map.of("APP_ERASURE_CRON", "* * * * * *");

    @Test
    void erasesAgainWhatAnOlderBackupBringsBack() throws Exception {
        Session owner;
        Session leaving;
        Session mechanic;
        UUID customer;
        UUID other;
        DriverManagerDataSource backup;
        JdbcClient restored;
        try (var jar = new RunningJar("before_the_restore", EVERY_SECOND)) {
            owner = jar.shops().registerOwner();
            customer = jar.shops().addCustomer(owner, "Ana Pop");
            jar.shops().addWork(owner, jar.shops().addVehicle(owner, customer));
            other = jar.shops().addCustomer(owner, "Dan Rus");
            mechanic = jar.shops().addColleague(owner, "MECHANIC");
            leaving = jar.shops().registerOwner();
            jar.shops().addCustomer(leaving, "Ana Pop");
            backup = SharedPostgres.restoreBackupOf("before_the_restore", "after_the_restore");
            restored = JdbcClient.create(backup);

            jar.shops().eraseCustomer(owner, customer);
            jar.api()
                    .post("/users/me/deletion")
                    .as(mechanic)
                    .json(accountDeletion(mechanic.password()))
                    .send()
                    .expect(204);
            jar.api()
                    .post("/shop/closure")
                    .as(leaving)
                    .json(closure(leaving.password()))
                    .send()
                    .expect(200);
            jar.jdbc()
                    .sql("UPDATE shops SET closed_at = closed_at - interval '31 days' WHERE id = ?")
                    .param(leaving.shopId())
                    .update();
            await().atMost(PATIENCE).until(() -> countOf(jar.jdbc(), "shops", leaving.shopId()) == 0);
            carryOver(jar.jdbc(), restored);
        }
        assertThat(countOf(restored, "customers", customer)).isOne();
        assertThat(countOf(restored, "shops", leaving.shopId())).isOne();
        assertThat(emailOf(restored, mechanic)).isEqualTo(mechanic.email());

        Map<String, String> onTheBackup = new HashMap<>(EVERY_SECOND);
        onTheBackup.put("SPRING_DATASOURCE_URL", backup.getUrl());
        try (var jar = new RunningJar("not_used_after_the_restore", onTheBackup)) {
            await().atMost(PATIENCE)
                    .until(() -> countOf(restored, "customers", customer) == 0
                            && countOf(restored, "shops", leaving.shopId()) == 0
                            && !emailOf(restored, mechanic).equals(mechanic.email()));

            assertThat(countOf(restored, "customers", other)).isOne();
            jar.shops().signIn(owner.email(), owner.password());
        }
    }

    /** As restore.sh does. */
    private static void carryOver(JdbcClient from, JdbcClient to) {
        List<Map<String, Object>> erased =
                from.sql("SELECT * FROM erasures").query().listOfRows();
        assertThat(erased).hasSize(3);
        for (Map<String, Object> row : erased) {
            to.sql("INSERT INTO erasures (subject, kind, shop_id, erased_at) VALUES (?, ?, ?, ?)")
                    .params(row.get("subject"), row.get("kind"), row.get("shop_id"), row.get("erased_at"))
                    .update();
        }
    }

    private static String emailOf(JdbcClient database, Session someone) {
        return database.sql("SELECT email FROM users WHERE id = ?")
                .param(someone.userId())
                .query(String.class)
                .single();
    }

    private static long countOf(JdbcClient database, String table, UUID id) {
        return database.sql("SELECT count(*) FROM " + table + " WHERE id = ?")
                .param(id)
                .query(Long.class)
                .single();
    }
}
