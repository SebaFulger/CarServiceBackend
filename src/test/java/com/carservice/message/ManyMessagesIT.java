package com.carservice.message;

import static com.carservice.support.Bodies.newVehicle;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.carservice.support.ApiResponse;
import com.carservice.support.Bodies;
import com.carservice.support.Race;
import com.carservice.support.RunningJar;
import com.carservice.support.Session;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * One shop cannot end the API for all others with what it has said to its customers, with the heap of production. Before, a
 * single account could: with 300,000 calls noted, four people on the first page were enough, and then the planning alone.
 */
class ManyMessagesIT {

    private static final Duration PATIENCE = Duration.ofMinutes(2);
    private static final LocalDate TODAY = LocalDate.now(ZoneId.of("Europe/Bucharest"));

    @Test
    void answersAndPlansForAShopWithAMillionMessages() throws Exception {
        try (var jar = new RunningJar(
                "many_messages",
                Map.of(
                        "JDK_JAVA_OPTIONS", "-Xmx512m -XX:+ExitOnOutOfMemoryError",
                        // This is about memory. On a slow machine whoever waits for a connection may wait for long.
                        "SPRING_DATASOURCE_HIKARI_CONNECTIONTIMEOUT", "60000",
                        "APP_MESSAGES_PLANCRON", "*/5 * * * * *",
                        "APP_MESSAGES_SENDCRON", "-"))) {
            Session owner = jar.shops().registerOwner();
            UUID ana = jar.shops().addCustomerWithEmail(owner, Bodies.newEmail());
            UUID car = jar.api()
                    .post("/vehicles")
                    .as(owner)
                    .json(with(with(newVehicle(), "customerId", ana), "inspectionExpiresOn", TODAY.plusDays(2)))
                    .send()
                    .expect(201)
                    .id();
            // About older days of this one car, as somebody gets them who changes the day and notes a call again and
            // again.
            insert(jar, """
                    INSERT INTO customer_messages (id, shop_id, customer_id, vehicle_id, kind, subject_id, occasion, about_on,
                        channel, status, due_at, expires_at, attempts, parts, created_by, created_at, sent_at)
                    SELECT gen_random_uuid(), :shop, :customer, :car, 'INSPECTION', :car, '2026-01-31/' || i, '2026-01-31',
                        'PHONE', 'SENT', now(), now(), 0, 0, :user, now(), now() FROM generate_series(1, 1000000) AS i""", owner, ana, car);
            // And a shop far over the target size, where everything is due and was said.
            insert(jar, """
                    INSERT INTO vehicles (id, shop_id, customer_id, license_plate, brand, model, inspection_expires_on,
                        insurance_expires_on, road_tax_expires_on, version, created_at, updated_at)
                    SELECT gen_random_uuid(), :shop, :customer, 'X' || i, 'x', 'y', current_date + 3, current_date + 4,
                        current_date + 5, 0, now(), now() FROM generate_series(1, 20000) AS i WHERE :car IS NOT NULL AND :user IS NOT NULL""", owner, ana, car);
            insert(jar, """
                    INSERT INTO customer_messages (id, shop_id, customer_id, vehicle_id, kind, subject_id, occasion, about_on,
                        channel, status, due_at, expires_at, attempts, parts, created_by, created_at, sent_at)
                    SELECT gen_random_uuid(), :shop, :customer, v.id, paper.kind, v.id, paper.day || '/' || which, paper.day,
                        'EMAIL', 'SENT', now(), now(), 0, 0, :user, now(), now()
                      FROM vehicles v CROSS JOIN LATERAL (VALUES ('INSPECTION', inspection_expires_on),
                           ('INSURANCE', insurance_expires_on), ('ROAD_TAX', road_tax_expires_on)) AS paper (kind, day)
                           CROSS JOIN (VALUES ('30'), ('7'), ('PHONE')) AS said (which)
                     WHERE v.shop_id = :shop AND v.id <> :car""", owner, ana, car);
            jar.jdbc().sql("ANALYZE").update();
            // Not before, or the planning writes the same rows at the same moment, and the two wait for each other.
            jar.shops().tellCustomersAbout(owner, "INSPECTION", "INSURANCE", "ROAD_TAX");

            for (String path : List.of("/today", "/reminders?told=false", "/reminders?told=true", "/reminders")) {
                List<ApiResponse> answers =
                        Race.of(12, () -> jar.api().get(path).as(owner).send());
                assertThat(answers).as(path).allSatisfy(answer -> answer.expect(200));
            }
            // The one car that nobody was told about, which may have been planned before all the others were there.
            jar.jdbc()
                    .sql("DELETE FROM customer_messages WHERE vehicle_id = ? AND status = 'WAITING'")
                    .param(car)
                    .update();
            await().atMost(PATIENCE).until(() -> isPlanned(jar, car));
            Session neighbour = jar.shops().registerOwner();
            jar.api().get("/today").as(neighbour).send().expect(200);
        }
    }

    private static boolean isPlanned(RunningJar jar, UUID car) {
        return jar.jdbc().sql("""
                                SELECT count(*) FROM customer_messages
                                 WHERE vehicle_id = ? AND kind = 'INSPECTION' AND status = 'WAITING'""").param(car).query(Long.class).single() == 1;
    }

    private static void insert(RunningJar jar, String statement, Session owner, UUID customer, UUID car) {
        jar.jdbc()
                .sql(statement)
                .param("shop", owner.shopId())
                .param("customer", customer)
                .param("car", car)
                .param("user", owner.userId())
                .update();
    }
}
