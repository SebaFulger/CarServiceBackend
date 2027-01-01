package com.carservice.message;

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
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;

/** A server that sends no SMS, or none any more. It is Tuesday, 12 January 2027, 10:00. */
@IntegrationTest
@TestPropertySource(properties = "app.sms.provider=")
class SmsWithoutProviderIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private Messenger messenger;

    @Autowired
    private Mailbox mailbox;

    @Autowired
    private TestClock clock;

    @Autowired
    private JdbcClient jdbc;

    private Session owner;
    private String email;

    @BeforeEach
    void openAShop() {
        clock.moveTo(Instant.parse("2027-01-12T08:00:00Z"));
        owner = shops.registerOwner();
        shops.tellCustomersAbout(owner, "INSPECTION", "APPOINTMENT");
        email = Bodies.newEmail();
    }

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @Test
    void writesByEmailToWhoeverWouldRatherHaveAnSms() {
        addCar(addCustomer(true));

        messenger.planAndSend(owner.shopId());

        assertThat(mailbox.unopened(email)).hasSize(1);
    }

    @Test
    void leavesWhoeverHasAgreedOnlyToSmsOnTheListToCall() {
        UUID car = addCar(addCustomer(false));
        api.post("/appointments")
                .as(owner)
                .json(with(
                        with(with(Bodies.newAppointment(), "vehicleId", car), "status", "CONFIRMED"),
                        "day",
                        "2027-01-19"))
                .send()
                .expect(201);

        messenger.planAndSend(owner.shopId());

        assertThat(states()).isZero();
        assertThat(api.get("/reminders?told=false").as(owner).send().expect(200).text())
                .contains("\"totalItems\":1");
    }

    @Test
    void saysThatSmsAreOffToWhoeverHasAgreedOnlyToThem() {
        assertThat(reachOf(addCustomer(false))).isEqualTo("{\"barrier\":\"SMS_OFF\"}");
        assertThat(reachOf(addCustomer(true))).isEqualTo("{\"channel\":\"EMAIL\"}");
    }

    private String reachOf(UUID customer) {
        return api.get("/customers/" + customer + "/reach")
                .as(owner)
                .send()
                .expect(200)
                .text();
    }

    /** The operator has taken it away while something waited. Nothing about the customer has changed, so somebody has to call. */
    @Test
    void dropsWhatCouldOnlyGoBySms() {
        addCar(addCustomer(true));
        messenger.planFor(owner.shopId());
        jdbc.sql("UPDATE customers SET email_consent_at = NULL WHERE shop_id = ?")
                .param(owner.shopId())
                .update();
        jdbc.sql("UPDATE customer_messages SET channel = 'SMS' WHERE shop_id = ?")
                .param(owner.shopId())
                .update();

        messenger.send();

        assertThat(jdbc.sql("SELECT status || ' ' || reason FROM customer_messages WHERE shop_id = ?")
                        .param(owner.shopId())
                        .query(String.class)
                        .single())
                .isEqualTo("SKIPPED NOT_ALLOWED");
    }

    @Test
    void showsTheTrueNumbersAllTheSame() {
        jdbc.sql("""
                        INSERT INTO customer_messages (id, shop_id, kind, channel, status, due_at, expires_at, attempts, parts,
                                                       created_at)
                        VALUES (gen_random_uuid(), ?, 'INSPECTION', 'SMS', 'SENT', '2027-01-05', '2027-01-05', 1, 2, '2027-01-05')""").param(owner.shopId()).update();

        assertThat(api.get("/shop/settings").as(owner).send().expect(200).text())
                .contains("\"sms\":{\"available\":false,\"used\":2,\"limit\":100}");
    }

    private long states() {
        return jdbc.sql("SELECT count(*) FROM customer_messages WHERE shop_id = ?")
                .param(owner.shopId())
                .query(Long.class)
                .single();
    }

    /** With a mobile number, consent for SMS and a wish for it. */
    private UUID addCustomer(boolean emailConsent) {
        return api.post("/customers")
                .as(owner)
                .json(with(with(Bodies.newCustomer(), "email", email), "emailConsent", emailConsent))
                .send()
                .expect(201)
                .id();
    }

    private UUID addCar(UUID customer) {
        return api.post("/vehicles")
                .as(owner)
                .json(with(with(newVehicle(), "customerId", customer), "inspectionExpiresOn", "2027-02-11"))
                .send()
                .expect(201)
                .id();
    }
}
