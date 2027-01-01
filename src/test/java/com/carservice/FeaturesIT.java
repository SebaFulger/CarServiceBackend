package com.carservice;

import static com.carservice.support.Bodies.link;
import static com.carservice.support.Bodies.newEmail;
import static com.carservice.support.Bodies.newShop;
import static com.carservice.support.Bodies.newVehicle;
import static com.carservice.support.Bodies.registration;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.message.Messenger;
import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.Bodies;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Mailbox;
import com.carservice.support.Session;
import com.carservice.support.SmsServer;
import com.carservice.support.TestAdmins;
import com.carservice.support.TestClock;
import com.carservice.support.TestFiles;
import com.carservice.support.TestShops;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/** What everybody sees while a platform admin has switched something off, and afterwards (ADR 0030). */
@IntegrationTest
class FeaturesIT {

    private static final String REASON = "Furnizorul are probleme";

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private TestAdmins admins;

    @Autowired
    private Messenger messenger;

    @Autowired
    private Mailbox mailbox;

    @Autowired
    private SmsServer provider;

    @Autowired
    private MeterRegistry metrics;

    @Autowired
    private TestClock clock;

    @Autowired
    private JdbcClient jdbc;

    private String adminEmail;
    private String admin;

    @BeforeEach
    void signInAnAdmin() {
        clock.moveTo(Instant.parse("2027-01-12T08:00:00Z"));
        adminEmail = admins.create();
        admin = admins.signIn(adminEmail);
    }

    @AfterEach
    void switchEverythingOnAgain() {
        for (JsonNode feature : features()) {
            change(feature.get("feature").stringValue(), true).expect(200);
        }
        clock.reset();
    }

    @Test
    void showsWhatIsOffAndWhoDidIt() {
        JsonNode answer = change("SMS", false).expect(200).json();

        assertThat(answer.get("feature").stringValue()).isEqualTo("SMS");
        assertThat(answer.get("enabled").booleanValue()).isFalse();
        JsonNode last = answer.get("changes").get(0);
        assertThat(last.get("enabled").booleanValue()).isFalse();
        assertThat(last.get("reason").stringValue()).isEqualTo(REASON);
        assertThat(last.get("changedBy").stringValue()).isEqualTo(adminEmail);
        assertThat(last.has("changedAt")).isTrue();
        assertThat(features()).hasSize(5).contains(answer);
    }

    @Test
    void wantsAReasonAndAFeatureThatExists() {
        api.put("/admin/features/SMS")
                .header("Authorization", "Bearer " + admin)
                .json(Map.of("enabled", false, "reason", "x"))
                .send()
                .expectError(400, "VALIDATION_FAILED", "reason TOO_SHORT");
        api.put("/admin/features/SMS")
                .header("Authorization", "Bearer " + admin)
                .json(Map.of("reason", REASON))
                .send()
                .expectError(400, "VALIDATION_FAILED", "enabled REQUIRED");
        change("PAYMENTS", false).expectError(400, "VALIDATION_FAILED", "feature INVALID_VALUE");
        assertThat(features()).allMatch(feature -> feature.get("enabled").booleanValue());
    }

    /** Both, because a monitor may ask either way. */
    @Test
    void saysThatItIsThere() {
        for (String method : List.of("GET", "HEAD")) {
            assertThat(api.call(method, "/health").send().expect(204).text()).isEmpty();
        }
    }

    /** A link that was refused works again afterwards. Colleagues can come meanwhile. */
    @Test
    void makesNoNewShops() {
        String token = shops.askForShop(newEmail());
        Session owner = shops.registerOwner();

        change("REGISTRATION", false).expect(200);

        assertThat(publicFeatures()).isEqualTo("{\"registration\":false,\"uploads\":true}");
        api.post("/auth/register").json(registration(newEmail())).send().expectError(403, "REGISTRATION_CLOSED");
        api.post("/auth/register/lookup").json(link(token)).send().expectError(403, "REGISTRATION_CLOSED");
        api.post("/auth/register/lookup").json(link("x")).send().expectError(403, "REGISTRATION_CLOSED");
        api.post("/auth/register/confirm").json(newShop(token)).send().expectError(403, "REGISTRATION_CLOSED");
        shops.addColleague(owner, "MECHANIC");

        change("REGISTRATION", true).expect(200);

        assertThat(publicFeatures()).isEqualTo("{\"registration\":true,\"uploads\":true}");
        api.post("/auth/register/confirm").json(newShop(token)).send().expect(204);
    }

    /** What waited leaves once. Nobody is told meanwhile, and nobody is counted as told. */
    @Test
    void sendsNoMessages() {
        Session owner = shops.registerOwner();
        shops.tellCustomersAbout(owner, "INSPECTION");
        String email = newEmail();
        UUID ana = shops.addCustomerWithEmail(owner, email);
        addCar(owner, ana);
        messenger.planFor(owner.shopId());
        assertThat(toldOn(owner)).isTrue();

        change("CUSTOMER_MESSAGES", false).expect(200);

        UUID dan = shops.addCustomerWithEmail(owner, newEmail());
        addCar(owner, dan);
        messenger.planFor(owner.shopId());
        messenger.sendOnce();
        assertThat(messagesOf(owner)).isEqualTo(1);
        assertThat(mailbox.unopened(email)).isEmpty();
        assertThat(toldOn(owner)).isFalse();
        assertThat(get(owner, "/customers/" + ana + "/reach").get("barrier").stringValue())
                .isEqualTo("PAUSED");
        assertThat(get(owner, "/shop/settings").get("barrier").stringValue()).isEqualTo("PAUSED");
        clock.moveTo(Instant.parse("2027-01-12T10:00:00Z"));
        assertThat(waiting()).isZero();

        change("CUSTOMER_MESSAGES", true).expect(200);

        assertThat(waiting()).isPositive();
        messenger.planAndSend(owner.shopId());
        messenger.planAndSend(owner.shopId());
        assertThat(mailbox.unopened(email)).hasSize(1);
        assertThat(messagesOf(owner)).isEqualTo(2);
        assertThat(get(owner, "/customers/" + ana + "/reach").has("barrier")).isFalse();
    }

    /** Whoever has agreed to email gets that, and the others have to be called. */
    @Test
    void sendsEmailsInsteadOfSms() {
        Session owner = shops.registerOwner();
        shops.tellCustomersAbout(owner, "INSPECTION");
        String phone = Bodies.newPhone();
        String email = newEmail();
        UUID both = addCustomer(owner, phone, email);
        UUID onlyPhone = addCustomer(owner, Bodies.newPhone(), null);
        assertThat(get(owner, "/customers/" + both + "/reach").get("channel").stringValue())
                .isEqualTo("SMS");

        change("SMS", false).expect(200);

        assertThat(get(owner, "/shop/settings").get("sms").get("available").booleanValue())
                .isFalse();
        assertThat(get(owner, "/customers/" + onlyPhone + "/reach")
                        .get("barrier")
                        .stringValue())
                .isEqualTo("SMS_OFF");
        addCar(owner, both);
        messenger.planAndSend(owner.shopId());
        assertThat(provider.receivedFor("4" + phone)).isEmpty();
        assertThat(mailbox.unopened(email)).hasSize(1);
    }

    /** What is there can still be seen. */
    @Test
    void takesNoFiles() {
        Session owner = shops.registerOwner();
        UUID car = shops.addVehicle(owner);
        shops.addFile(owner, car);

        change("UPLOADS", false).expect(200);

        assertThat(publicFeatures()).isEqualTo("{\"registration\":true,\"uploads\":false}");
        api.post("/uploads/attachments?fileName=fata.jpg&vehicleId=" + car)
                .as(owner)
                .file("image/jpeg", TestFiles.jpeg())
                .send()
                .expectError(503, "UPLOADS_UNAVAILABLE");
        api.put("/uploads/logo")
                .as(owner)
                .file("image/png", TestFiles.png())
                .send()
                .expectError(503, "UPLOADS_UNAVAILABLE");
        assertThat(api.get("/attachments?vehicleId=" + car)
                        .as(owner)
                        .send()
                        .expect(200)
                        .text())
                .contains("http");
    }

    private ApiResponse change(String feature, boolean enabled) {
        return api.put("/admin/features/" + feature)
                .header("Authorization", "Bearer " + admin)
                .json(Map.of("enabled", enabled, "reason", REASON))
                .send();
    }

    private List<JsonNode> features() {
        return api.get("/admin/features")
                .header("Authorization", "Bearer " + admin)
                .send()
                .expect(200)
                .json()
                .valueStream()
                .toList();
    }

    private String publicFeatures() {
        return api.get("/features").send().expect(200).text();
    }

    private JsonNode get(Session caller, String path) {
        return api.get(path).as(caller).send().expect(200).json();
    }

    /** Whether the first vehicle on the list of whom to call counts as told. */
    private boolean toldOn(Session owner) {
        return get(owner, "/reminders").get("items").get(0).get("due").get(0).has("told");
    }

    private double waiting() {
        return metrics.get("carservice.messages.waiting").gauge().value();
    }

    private long messagesOf(Session owner) {
        return jdbc.sql("SELECT count(*) FROM customer_messages WHERE shop_id = ?")
                .param(owner.shopId())
                .query(Long.class)
                .single();
    }

    private UUID addCustomer(Session owner, String phone, String email) {
        Map<String, Object> customer =
                with(with(with(Bodies.newCustomer(), "phone", phone), "email", email), "preferredChannel", "SMS");
        return api.post("/customers")
                .as(owner)
                .json(with(customer, "emailConsent", email != null))
                .send()
                .expect(201)
                .id();
    }

    private void addCar(Session owner, UUID customer) {
        api.post("/vehicles")
                .as(owner)
                .json(with(with(newVehicle(), "customerId", customer), "inspectionExpiresOn", "2027-02-05"))
                .send()
                .expect(201);
    }
}
