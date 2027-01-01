package com.carservice.message;

import static com.carservice.support.Bodies.newVehicle;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.Bodies;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Session;
import com.carservice.support.TestClock;
import com.carservice.support.TestShops;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/** What one shop may bring into the memory that all shops share, whatever it has saved. */
@IntegrationTest
class MessageBoundsIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private Messenger messenger;

    @Autowired
    private TestClock clock;

    @Autowired
    private TransactionTemplate transaction;

    @Autowired
    private JdbcClient jdbc;

    private Session owner;
    private UUID ana;

    @BeforeEach
    void openAShop() {
        clock.moveTo(Instant.parse("2027-01-12T10:00:00Z"));
        owner = shops.registerOwner();
        ana = shops.addCustomerWithEmail(owner, Bodies.newEmail());
    }

    @AfterEach
    void leaveNothingBehind() {
        jdbc.sql("DELETE FROM customer_messages WHERE shop_id = ?")
                .param(owner.shopId())
                .update();
        clock.reset();
    }

    @Test
    void looksAtFiveThousandDueDaysOfAKind() {
        jdbc.sql("""
                        INSERT INTO vehicles (id, shop_id, customer_id, license_plate, brand, model, inspection_expires_on, version,
                                              created_at, updated_at)
                        SELECT gen_random_uuid(), ?, ?, 'X' || i, 'x', 'y', '2027-02-05', 0, now(), now()
                          FROM generate_series(1, 5001) AS i""").params(owner.shopId(), ana).update();

        assertThat(api.get("/reminders")
                        .as(owner)
                        .send()
                        .expect(200)
                        .json()
                        .get("totalItems")
                        .intValue())
                .isEqualTo(5_000);
    }

    @Test
    void believesFiveThousandNoticesAfterARestore() {
        shops.tellCustomersAbout(owner, "APPOINTMENT");
        UUID car = shops.addVehicle(owner, ana);
        jdbc.sql("""
                        WITH booked AS (
                          INSERT INTO appointments (id, shop_id, kind, status, vehicle_id, customer_id, starts_at, ends_at, version,
                                                    created_at, updated_at)
                          SELECT gen_random_uuid(), :shop, 'VISIT', 'CONFIRMED', :car, :customer, '2027-03-01T08:00:00Z',
                                 '2027-03-01T09:00:00Z', 0, now(), now() FROM generate_series(1, 5001) RETURNING id)
                        INSERT INTO customer_messages (id, shop_id, customer_id, vehicle_id, kind, subject_id, occasion, about_on,
                                                       channel, status, reason, due_at, expires_at, attempts, parts, created_at)
                        SELECT gen_random_uuid(), :shop, :customer, :car, 'APPOINTMENT', id, '2027-01-12', '2027-03-01', 'EMAIL',
                               'SKIPPED', 'RESTORED', now(), now(), 0, 0, now() FROM booked""")
                .param("shop", owner.shopId())
                .param("car", car)
                .param("customer", ana)
                .update();
        jdbc.sql("UPDATE shop_settings SET messages_held = true WHERE shop_id = ?")
                .param(owner.shopId())
                .update();

        messenger.planFor(owner.shopId());

        assertThat(jdbc.sql("SELECT count(*) FROM appointments WHERE shop_id = ? AND announced_starts_at IS NOT NULL")
                        .param(owner.shopId())
                        .query(Long.class)
                        .single())
                .isEqualTo(5_000);
    }

    /** A shop can have any number of appointments for one car waiting for the morning. Calling about its papers needs none. */
    @Test
    void leavesTheMessagesAboutAppointmentsAloneWhenACallIsNoted() {
        shops.tellCustomersAbout(owner, "APPOINTMENT");
        UUID car = api.post("/vehicles")
                .as(owner)
                .json(with(with(newVehicle(), "customerId", ana), "inspectionExpiresOn", "2027-02-05"))
                .send()
                .expect(201)
                .id();
        api.post("/appointments")
                .as(owner)
                .json(with(
                        with(with(Bodies.newAppointment(), "vehicleId", car), "status", "CONFIRMED"),
                        "day",
                        "2027-01-19"))
                .send()
                .expect(201);

        transaction.executeWithoutResult(locked -> {
            jdbc.sql("SELECT id FROM customer_messages WHERE vehicle_id = ? FOR UPDATE")
                    .param(car)
                    .query(UUID.class)
                    .single();
            var call = Thread.ofVirtual()
                    .start(() ->
                            api.post("/vehicles/" + car + "/told").as(owner).send());
            assertThat(joins(call))
                    .as("noted while the other message is locked")
                    .isTrue();
        });
        assertThat(api.get("/vehicles/" + car + "/outlook").as(owner).send().text())
                .contains("\"channel\":\"PHONE\"");
    }

    private static boolean joins(Thread thread) {
        try {
            return thread.join(Duration.ofSeconds(5));
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }
}
