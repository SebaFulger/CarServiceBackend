package com.carservice.message;

import static com.carservice.support.Bodies.newAppointment;
import static com.carservice.support.Bodies.newVehicle;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.Bodies;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Mailbox;
import com.carservice.support.Session;
import com.carservice.support.TestClock;
import com.carservice.support.TestShops;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/** One queue for all shops, and none of them holds up the others (ADR 0023). */
@IntegrationTest
class MessageTurnsIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private Messenger messenger;

    @Autowired
    private MessageJob job;

    @Autowired
    private MessageQueue queue;

    @Autowired
    private Mailbox mailbox;

    @Autowired
    private TestClock clock;

    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    void emptyTheQueue() {
        clock.moveTo(Instant.parse("2027-01-12T08:00:00Z"));
        jdbc.sql("DELETE FROM customer_messages WHERE status = 'WAITING'").update();
    }

    @AfterEach
    void leaveNothingBehind() {
        jdbc.sql("DELETE FROM customer_messages WHERE status = 'WAITING'").update();
        clock.reset();
    }

    /** As in the audit, where the message of the small shop left in the 31st run, five minutes later. */
    @Test
    void sendsAnAppointmentInTheNextRunWhateverAnotherShopHasWaiting() {
        Session large = shops.registerOwner();
        shops.tellCustomersAbout(large, "INSPECTION");
        addCars(large, 3_000);
        messenger.planFor(large.shopId());
        Session small = shops.registerOwner();
        shops.tellCustomersAbout(small, "APPOINTMENT");
        String email = Bodies.newEmail();
        UUID car = api.post("/vehicles")
                .as(small)
                .json(with(newVehicle(), "customerId", shops.addCustomerWithEmail(small, email)))
                .send()
                .expect(201)
                .id();
        api.post("/appointments")
                .as(small)
                .json(with(with(with(newAppointment(), "status", "CONFIRMED"), "vehicleId", car), "day", "2027-01-19"))
                .send()
                .expect(201);

        clock.advance(Duration.ofMinutes(6));
        job.sendDue();
        assertThat(mailbox.unopened(email)).hasSize(1);

        // Its 30 of the day, and then the rest goes to tomorrow at once.
        for (int run = 0; run < 7; run++) {
            job.sendDue();
        }
        assertThat(count(large, "status = 'SENT'")).isEqualTo(30);
        assertThat(count(large, "status = 'WAITING' AND due_at = '2027-01-13T08:00:00Z'"))
                .isEqualTo(2_970);
    }

    /** What would be too late tomorrow ends today, also in one step. */
    @Test
    void skipsAtOnceWhatCannotWait() {
        Session large = shops.registerOwner();
        shops.tellCustomersAbout(large, "INSPECTION");
        addCars(large, 100);
        jdbc.sql("UPDATE vehicles SET inspection_expires_on = '2027-01-12' WHERE shop_id = ?")
                .param(large.shopId())
                .update();
        messenger.planFor(large.shopId());
        for (int run = 0; run < 8; run++) {
            job.sendDue();
        }

        assertThat(count(large, "status = 'SENT'")).isEqualTo(30);
        assertThat(count(large, "status = 'SKIPPED' AND reason = 'SHOP_LIMIT'")).isEqualTo(70);
    }

    /** With more shops than there is room for, whoever was not served is first in the next run. */
    @Test
    void servesEveryShopBeforeAnyIsServedAgain() {
        jdbc.sql("""
                        INSERT INTO shops (id, name, currency, time_zone, status, version, created_at, updated_at, language)
                        SELECT gen_random_uuid(), 'Turn', 'RON', 'Europe/Bucharest', 'SUSPENDED', 0, now(), now(), 'RO'
                          FROM generate_series(1, 150)""").update();
        jdbc.sql("""
                        INSERT INTO customer_messages (id, shop_id, kind, channel, status, due_at, expires_at, attempts, parts,
                                                       created_at)
                        SELECT gen_random_uuid(), id, 'INSPECTION', 'EMAIL', 'WAITING', '2027-01-12T08:00:00Z', '2027-02-01', 0, 0,
                               now()
                          FROM shops, generate_series(1, 3) WHERE name = 'Turn'""").update();

        Set<UUID> served = new HashSet<>();
        for (int run = 0; run < 2; run++) {
            queue.findDue().forEach(due -> served.add(due.shopId()));
        }

        assertThat(served).hasSize(150);
    }

    /** With an inspection that ends in 24 days, each of a customer of its own. */
    private void addCars(Session owner, int cars) {
        jdbc.sql("""
                        INSERT INTO customers (id, shop_id, name, email, email_consent_at, version, created_at, updated_at)
                        SELECT gen_random_uuid(), ?, 'n' || i, 'n' || i || '@flood.test', now(), 0, now(), now()
                          FROM generate_series(1, ?) AS i""").params(owner.shopId(), cars).update();
        jdbc.sql("""
                        INSERT INTO vehicles (id, shop_id, customer_id, license_plate, brand, model, inspection_expires_on, version,
                                              created_at, updated_at)
                        SELECT gen_random_uuid(), shop_id, id, 'FL' || substr(name, 2), 'x', 'y', '2027-02-05', 0, now(), now()
                          FROM customers WHERE shop_id = ?""").param(owner.shopId()).update();
    }

    private long count(Session owner, String condition) {
        return jdbc.sql("SELECT count(*) FROM customer_messages WHERE shop_id = ? AND " + condition)
                .param(owner.shopId())
                .query(Long.class)
                .single();
    }
}
