package com.carservice.message;

import static com.carservice.support.Bodies.customerChange;
import static com.carservice.support.Bodies.link;
import static com.carservice.support.Bodies.newCustomer;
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
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/** What the pages of a vehicle, a customer and the settings promise. It is Tuesday, 12 January 2027, 12:00 in Bucharest. */
@IntegrationTest
class MessageOutlookIT {

    private static final ZoneId BUCHAREST = ZoneId.of("Europe/Bucharest");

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
    private UUID ana;

    @BeforeEach
    void openAShop() {
        clock.moveTo(Instant.parse("2027-01-12T10:00:00Z"));
        jdbc.sql("DELETE FROM customer_messages WHERE status = 'WAITING' OR channel = 'SMS'")
                .update();
        owner = shops.registerOwner();
        shops.tellCustomersAbout(owner, "INSPECTION", "MAINTENANCE");
        email = Bodies.newEmail();
        ana = shops.addCustomerWithEmail(owner, email);
    }

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    /** Compared with the jobs, which run twice a day until two months later. */
    @ParameterizedTest(name = "expires on {0}")
    @CsvSource(
            nullValues = "-",
            value = {
                // Thirty days before it, and that one is a Sunday, so the day after.
                "2027-02-20, 2027-01-21",
                "2027-02-16, 2027-01-18",
                // In the middle of the first time, and after it.
                "2027-02-05, 2027-01-12",
                "2027-01-27, 2027-01-12",
                "2027-01-26, 2027-01-19",
                "2027-01-19, 2027-01-12",
                "2027-01-12, 2027-01-12",
                // Seven days before is a Sunday
                "2027-01-24, 2027-01-18",
                "2027-01-11, -"
            })
    void saysOnWhichDayAPaperBringsAMessage(String expiresOn, @Nullable String day) {
        UUID car = addCar(Map.of("inspectionExpiresOn", expiresOn));

        JsonNode items = itemsOf(car);

        assertThat(items).hasSize(day == null ? 0 : 1);
        if (day != null) {
            assertThat(items.get(0))
                    .hasToString(
                            "{\"kind\":\"INSPECTION\",\"next\":{\"day\":\"%s\",\"channel\":\"EMAIL\"}}".formatted(day));
        }
        assertThat(firstSentTo(car)).isEqualTo(day);
    }

    /** At nine in the evening nothing leaves any more, so it is the next day. */
    @Test
    void looksAtTheHourToday() {
        UUID car = addCar(Map.of("inspectionExpiresOn", "2027-02-05"));
        clock.moveTo(Instant.parse("2027-01-12T19:00:00Z"));
        owner = shops.signIn(owner.email(), owner.password());

        assertThat(itemsOf(car).get(0).get("next").get("day").stringValue()).isEqualTo("2027-01-13");
    }

    /** After the first message comes the second, and after a call nothing. */
    @Test
    void saysWhatWasToldAndWhatFollows() {
        UUID car = addCar(Map.of("inspectionExpiresOn", "2027-02-05"));
        messenger.planFor(owner.shopId());
        JsonNode waiting = itemsOf(car).get(0);
        assertThat(waiting.get("told").get("status").stringValue()).isEqualTo("WAITING");
        assertThat(waiting.get("next").get("day").stringValue()).isEqualTo("2027-01-29");

        messenger.send();
        JsonNode sent = itemsOf(car).get(0);
        assertThat(sent.get("told").get("status").stringValue()).isEqualTo("SENT");
        assertThat(sent.get("next").get("day").stringValue()).isEqualTo("2027-01-29");

        api.post("/vehicles/" + car + "/told").as(owner).send().expect(204);
        JsonNode called = itemsOf(car).get(0);
        assertThat(called.get("told").get("channel").stringValue()).isEqualTo("PHONE");
        assertThat(called.has("next")).isFalse();
    }

    /**
     * It was planned in the evening for the next morning, and then something came in between. Nobody is told, so the page does not
     * say so, and the car is on the list to call at once and not only once the message is dropped.
     */
    @ParameterizedTest
    @ValueSource(
            strings = {"consent", "stopped by the platform", "premium number", "switched off", "no address", "refused"})
    void countsNothingAsToldThatWaitsAndWillBeDropped(String why) {
        UUID car = addCar(Map.of("inspectionExpiresOn", "2027-02-05"));
        clock.moveTo(Instant.parse("2027-01-12T19:00:00Z"));
        messenger.planFor(owner.shopId());
        owner = shops.signIn(owner.email(), owner.password());
        assertThat(itemsOf(car).get(0).get("told").get("status").stringValue()).isEqualTo("WAITING");
        assertThat(toCall()).isZero();
        assertThat(listed("?told=true")).contains("\"told\":{\"channel\":\"EMAIL\",\"status\":\"WAITING\"");

        switch (why) {
            case "consent" -> change("UPDATE customers SET email_consent_at = NULL WHERE shop_id = ?");
            case "stopped by the platform" -> change("UPDATE shops SET messages_blocked_at = now() WHERE id = ?");
            case "premium number" -> change("UPDATE shops SET phone = '0900 123 456' WHERE id = ?");
            case "switched off" -> shops.tellCustomersAbout(owner, "MAINTENANCE");
            case "no address" -> change("UPDATE customers SET email = NULL WHERE shop_id = ?");
            default -> refuse(car);
        }

        assertThat(itemsOf(car)).isEmpty();
        assertThat(toCall()).isOne();
        assertThat(listed("?told=true")).contains("\"totalItems\":0");
        assertThat(listed("?told=false")).contains(car.toString()).doesNotContain("WAITING");
        clock.moveTo(Instant.parse("2027-01-13T08:01:00Z"));
        messenger.send();
        assertThat(mailbox.unopened(email)).isEmpty();
    }

    /** They were told of the day a week ago, or perhaps, and that still shows when the message that waits will be dropped. */
    @Test
    void showsWhatHasLeftInsteadOfWhatWillBeDropped() {
        UUID car = addCar(Map.of("inspectionExpiresOn", "2027-01-20"));
        jdbc.sql("""
                        INSERT INTO customer_messages (id, shop_id, customer_id, vehicle_id, kind, subject_id, occasion, about_on,
                            channel, recipient, status, due_at, expires_at, attempts, parts, created_at)
                        VALUES (gen_random_uuid(), ?, ?, ?, 'INSPECTION', ?, '2027-01-20/30', '2027-01-20', 'EMAIL', ?, 'UNKNOWN',
                                '2026-12-28T09:00:00Z', '2027-01-05', 1, 0, '2026-12-28')""").params(owner.shopId(), ana, car, car, email).update();
        clock.moveTo(Instant.parse("2027-01-13T05:00:00Z"));
        messenger.planFor(owner.shopId());
        owner = shops.signIn(owner.email(), owner.password());
        assertThat(itemsOf(car).get(0).get("told").get("status").stringValue()).isEqualTo("WAITING");

        change("UPDATE customers SET email_consent_at = NULL WHERE shop_id = ?");

        assertThat(itemsOf(car).get(0).get("told").get("status").stringValue()).isEqualTo("UNKNOWN");
    }

    /** Five have gone to this address today, so this one is dropped. The next one is a week before. */
    @Test
    void doesNotPromiseASixthMessageToday() {
        for (int i = 20; i < 25; i++) {
            addCar(Map.of("inspectionExpiresOn", "2027-02-03", "licensePlate", "CJ " + i + " ABC"));
        }
        messenger.planAndSend(owner.shopId());
        assertThat(mailbox.unopened(email)).hasSize(5);
        UUID car = addCar(Map.of("inspectionExpiresOn", "2027-02-05"));

        assertThat(itemsOf(car).get(0).get("next").get("day").stringValue()).isEqualTo("2027-01-29");
        assertThat(firstSentTo(car)).isEqualTo("2027-01-29");
    }

    /** What the shop has no room for today leaves tomorrow, unless that is too late. */
    @ParameterizedTest
    @CsvSource(
            nullValues = "-",
            value = {"2027-02-05, 2027-01-13", "2027-01-12, -"})
    void movesAReminderToTomorrowIfTheShopHasSentEnough(String expiresOn, @Nullable String day) {
        jdbc.sql("""
                        INSERT INTO customer_messages (id, shop_id, kind, channel, status, due_at, expires_at, attempts, parts, created_at)
                        SELECT gen_random_uuid(), ?, 'INSPECTION', 'EMAIL', 'SENT', at, at, 1, 0, at
                          FROM (SELECT '2027-01-12T08:30:00Z'::timestamptz AS at) AS moment, generate_series(1, 30)""").param(owner.shopId()).update();
        UUID car = addCar(Map.of("inspectionExpiresOn", expiresOn));

        JsonNode items = itemsOf(car);

        assertThat(items).hasSize(day == null ? 0 : 1);
        if (day != null) {
            assertThat(items.get(0).get("next").get("day").stringValue()).isEqualTo(day);
        }
        assertThat(firstSentTo(car)).isEqualTo(day);
    }

    /** Until the first planning, which notes what is due and sends it to nobody. What is due only later still comes. */
    @ParameterizedTest
    @CsvSource(
            nullValues = "-",
            value = {"2027-02-05, 2027-01-29", "2027-01-17, -", "2027-03-05, 2027-02-03"})
    void promisesNothingThatIsDueWhileTheShopIsHeld(String expiresOn, @Nullable String day) {
        UUID car = addCar(Map.of("inspectionExpiresOn", expiresOn));
        change("UPDATE shop_settings SET messages_held = true WHERE shop_id = ?");

        JsonNode items = itemsOf(car);

        assertThat(items).hasSize(day == null ? 0 : 1);
        if (day != null) {
            assertThat(items.get(0).get("next").get("day").stringValue()).isEqualTo(day);
        }
        assertThat(firstSentTo(car)).isEqualTo(day);
    }

    /** Sixty days after the last message about the same work, and as long as it is not a month overdue. */
    @ParameterizedTest(name = "told on {0}, due on {1}")
    @CsvSource(
            nullValues = "-",
            value = {
                "-, 2027-02-20, 2027-02-06",
                "-, 2026-12-20, 2027-01-12",
                "-, 2026-12-12, -",
                "2026-12-01, 2027-02-10, 2027-01-30",
                "2026-12-01, 2027-01-05, 2027-01-30",
                "2026-12-20, 2027-01-05, -",
                // Told long enough ago, so its own time counts.
                "2026-10-01, 2027-02-20, 2027-02-06"
            })
    void saysOnWhichDayWorkBringsAMessage(@Nullable String told, String dueOn, @Nullable String day) {
        UUID car = addCar(Map.of());
        UUID oil = shops.addTemplate(owner);
        String doneOn = LocalDate.parse(dueOn).minusMonths(6).toString();
        api.put("/vehicles/" + car + "/maintenance/" + oil)
                .as(owner)
                .json(Map.of("intervalMonths", 6, "doneOn", doneOn))
                .send()
                .expect(200);
        if (told != null) {
            // About the time before this one.
            jdbc.sql("""
                            INSERT INTO customer_messages (id, shop_id, customer_id, vehicle_id, kind, subject_id, occasion, about_on,
                                channel, recipient, status, due_at, expires_at, attempts, parts, created_at)
                            SELECT gen_random_uuid(), ?, ?, ?, 'MAINTENANCE', ?, '2026-01-01', '2026-07-01', 'EMAIL', ?, 'SENT', at, at,
                                   1, 0, at FROM (SELECT (? || 'T10:00:00Z')::timestamptz AS at) AS moment""").params(owner.shopId(), ana, car, oil, email, told).update();
        }

        JsonNode items = itemsOf(car);

        assertThat(items).hasSize(day == null ? 0 : 1);
        if (day != null) {
            assertThat(items.get(0).get("jobTemplateId").stringValue()).isEqualTo(oil.toString());
            assertThat(items.get(0).get("next").get("day").stringValue()).isEqualTo(day);
        }
        assertThat(firstSentTo(car)).isEqualTo(day);
    }

    /** The same for a shop that says nothing about it, a customer who does not agree, and a car without a customer. */
    @Test
    void promisesNothingThatCannotArrive() {
        UUID car = addCar(Map.of("inspectionExpiresOn", "2027-02-05", "insuranceExpiresOn", "2027-02-05"));
        assertThat(itemsOf(car))
                .extracting(item -> item.get("kind").stringValue())
                .containsExactly("INSPECTION");

        api.post("/vehicles/" + car + "/told").as(owner).send().expect(204);
        api.put("/customers/" + ana)
                .as(owner)
                .json(with(with(customerChange(0), "smsConsent", false), "emailConsent", false))
                .send()
                .expect(200);
        // What they were told stays, also where the shop sends nothing.
        assertThat(itemsOf(car))
                .allSatisfy(item -> assertThat(item.has("next")).isFalse())
                .extracting(item -> item.get("kind").stringValue() + " "
                        + item.get("told").get("channel").stringValue())
                .containsExactly("INSPECTION PHONE", "INSURANCE PHONE");

        assertThat(itemsOf(shops.addVehicle(owner))).isEmpty();
    }

    /** The one who has the car now. */
    @Test
    void leavesOutWhatAFormerCustomerWasTold() {
        UUID car = addCar(Map.of("inspectionExpiresOn", "2027-02-05"));
        messenger.planAndSend(owner.shopId());
        api.put("/vehicles/" + car + "/customer")
                .as(owner)
                .json(Bodies.ownerChange(shops.addCustomerWithEmail(owner, Bodies.newEmail()), "TRANSFER", 0))
                .send()
                .expect(200);

        JsonNode item = itemsOf(car).get(0);

        assertThat(item.has("told")).isFalse();
        assertThat(item.get("next").get("day").stringValue()).isEqualTo("2027-01-12");
    }

    @ParameterizedTest
    @CsvSource(
            nullValues = "-",
            value = {
                // Consents, preferred, email, phone; the answer
                "both, SMS, ana, mobile, SMS",
                "both, EMAIL, ana, mobile, EMAIL",
                "both, SMS, ana, 0264 123 456, EMAIL",
                "email, SMS, ana, mobile, EMAIL",
                "sms, EMAIL, ana, mobile, SMS",
                "none, EMAIL, ana, mobile, NO_CONSENT",
                "sms, SMS, ana, 0264 123 456, NO_MOBILE_NUMBER",
                "sms, SMS, ana, -, NO_ADDRESS",
                "email, EMAIL, -, mobile, NO_ADDRESS"
            })
    void saysHowACustomerIsReached(
            String consents, String preferred, @Nullable String hasEmail, @Nullable String phone, String answer) {
        Map<String, Object> body = new HashMap<>(newCustomer());
        body.put("preferredChannel", preferred);
        body.put("smsConsent", consents.equals("both") || consents.equals("sms"));
        body.put("emailConsent", consents.equals("both") || consents.equals("email"));
        body.put("email", hasEmail == null ? null : Bodies.newEmail());
        body.put("phone", "mobile".equals(phone) ? Bodies.newPhone() : phone);
        UUID customer =
                api.post("/customers").as(owner).json(body).send().expect(201).id();

        JsonNode reach = reachOf(customer);

        boolean reached = answer.equals("SMS") || answer.equals("EMAIL");
        assertThat(reach).hasToString("{\"%s\":\"%s\"}".formatted(reached ? "channel" : "barrier", answer));
    }

    /** One after the other, each in front of the one before, as the contract has them. */
    @Test
    void namesTheFirstOfSeveralReasons() {
        UUID car = addCar(Map.of());
        jdbc.sql("""
                        INSERT INTO customer_messages (id, shop_id, customer_id, vehicle_id, kind, subject_id, occasion, about_on,
                            channel, recipient, status, reason, due_at, expires_at, attempts, parts, created_at)
                        VALUES (gen_random_uuid(), ?, ?, ?, 'INSPECTION', ?, '2026-01-01/7', '2026-01-01', 'EMAIL', ?, 'FAILED',
                                'ADDRESS_REFUSED', now(), now(), 1, 0, now())""").params(owner.shopId(), ana, car, car, email).update();
        assertBarrier("ADDRESS_REFUSED");

        api.put("/customers/" + ana)
                .as(owner)
                .json(with(with(with(customerChange(0), "email", email), "smsConsent", false), "emailConsent", false))
                .send()
                .expect(200);
        assertBarrier("NO_CONSENT");

        String token = messenger.sendALink(owner.shopId(), ana, car);
        api.post("/messages/link/stop").json(link(token)).send().expect(204);
        assertBarrier("STOPPED");

        shops.tellCustomersAbout(owner);
        assertBarrier("SWITCHED_OFF");

        api.post("/customers/" + ana + "/archive").as(owner).send().expect(200);
        assertBarrier("ARCHIVED");

        change("UPDATE shops SET phone = '+40 900 123 456' WHERE id = ?");
        assertBarrier("PREMIUM_NUMBER");

        change("UPDATE shops SET messages_blocked_at = now() WHERE id = ?");
        assertBarrier("BLOCKED_BY_PLATFORM");
    }

    /** Somebody has ticked it for a person who had said no as another customer. */
    @Test
    void saysThatSomebodyWithTheSameAddressHasSaidNo() {
        UUID again = shops.addCustomerWithEmail(owner, email.toUpperCase());
        UUID car = addCar(Map.of());
        assertThat(reachOf(again)).hasToString("{\"channel\":\"EMAIL\"}");
        api.post("/messages/link/stop")
                .json(link(messenger.sendALink(owner.shopId(), ana, car)))
                .send()
                .expect(204);
        UUID samePhone = api.post("/customers")
                .as(owner)
                .json(with(with(newCustomer(), "email", Bodies.newEmail()), "phone", "0264 123 456 / +40 700 000 102"))
                .send()
                .expect(201)
                .id();
        UUID sameEmail = api.post("/customers")
                .as(owner)
                .json(with(with(newCustomer(), "email", email.toUpperCase()), "phone", Bodies.newPhone()))
                .send()
                .expect(201)
                .id();
        UUID nobody = api.post("/customers")
                .as(owner)
                .json(with(with(newCustomer(), "email", Bodies.newEmail()), "phone", Bodies.newPhone()))
                .send()
                .expect(201)
                .id();

        assertThat(reachOf(samePhone).get("addressStoppedAt").stringValue()).startsWith("2027-01-12T10:0");
        assertThat(reachOf(samePhone).has("channel")).isTrue();
        assertThat(reachOf(sameEmail).get("addressStoppedAt").stringValue()).startsWith("2027-01-12T10:0");
        assertThat(reachOf(nobody).has("addressStoppedAt")).isFalse();
    }

    /** One of each kind is what an owner agrees to, so it has to be what the customers get. */
    @Test
    void showsEverySentenceAsItWouldArrive() {
        JsonNode examples =
                api.get("/shop/settings/messages").as(owner).send().expect(200).json();

        assertThat(examples.get("senderName").stringValue()).isEqualTo("Auto Popescu prin CarService");
        assertThat(examples.get("items"))
                .extracting(example -> example.get("notice").stringValue() + ": "
                        + example.get("subject").stringValue())
                .containsExactly(
                        "APPOINTMENT: Te așteptăm joi 11.02.2027 la 10:00 cu B123ABC.",
                        "APPOINTMENT: Programarea pentru B123ABC s-a mutat pe joi 11.02.2027 la 10:00.",
                        "APPOINTMENT: Programarea din 11.02.2027, ora 10:00, pentru B123ABC este anulată.",
                        "APPOINTMENT: Te așteptăm mâine, 11.02.2027, la 10:00 cu B123ABC.",
                        "INSPECTION: ITP-ul mașinii B123ABC expiră pe 11.02.2027.",
                        "INSURANCE: RCA-ul mașinii B123ABC expiră pe 11.02.2027.",
                        "ROAD_TAX: Rovinieta mașinii B123ABC expiră pe 11.02.2027.",
                        "MAINTENANCE: B123ABC se apropie de Schimb ulei și filtre (11.02.2027).",
                        "MAINTENANCE: B123ABC se apropie de Schimb ulei și filtre (152.500 km).",
                        "MAINTENANCE: B123ABC se apropie de Schimb ulei și filtre (11.02.2027 sau 152.500 km).",
                        "MAINTENANCE: B123ABC a trecut de Schimb ulei și filtre (07.01.2027).",
                        "MAINTENANCE: B123ABC a trecut de Schimb ulei și filtre (152.500 km).");

        addCar(Map.of("licensePlate", "B 123 ABC", "inspectionExpiresOn", "2027-02-11"));
        messenger.planAndSend(owner.shopId());
        String real = mailbox.next(email).text();
        String example = examples.get("items").get(4).get("email").stringValue();
        assertThat(example).isEqualToNormalizingNewlines(real.replaceAll("#[A-Za-z0-9_-]{22}", "#" + "x".repeat(22)));
        assertThat(examples.get("items").get(4).get("sms").stringValue())
                .isEqualTo("Auto Popescu: ITP-ul masinii B123ABC expira pe 11.02.2027. Tel 0700000100. Stop: "
                        + "https://carservice.test/m#" + "x".repeat(22));
    }

    /** About something else, some time ago. */
    private void refuse(UUID car) {
        jdbc.sql("""
                        INSERT INTO customer_messages (id, shop_id, customer_id, vehicle_id, kind, subject_id, occasion, about_on,
                            channel, recipient, status, reason, due_at, expires_at, attempts, parts, created_at)
                        VALUES (gen_random_uuid(), ?, ?, ?, 'INSPECTION', ?, '2026-01-01/7', '2026-01-01', 'EMAIL', ?, 'FAILED',
                                'ADDRESS_REFUSED', '2026-01-01', '2026-01-01', 1, 0, '2026-01-01')""").params(owner.shopId(), ana, car, car, email).update();
    }

    private int toCall() {
        return api.get("/today")
                .as(owner)
                .send()
                .expect(200)
                .json()
                .get("vehiclesToCall")
                .intValue();
    }

    private String listed(String filter) {
        return api.get("/reminders" + filter).as(owner).send().expect(200).text();
    }

    private void assertBarrier(String barrier) {
        assertThat(reachOf(ana)).hasToString("{\"barrier\":\"%s\"}".formatted(barrier));
    }

    private void change(String statement) {
        jdbc.sql(statement).param(owner.shopId()).update();
    }

    /** The day on which something leaves about a car, or null if nothing does in two months. */
    private @Nullable String firstSentTo(UUID car) {
        LocalDate first = LocalDate.of(2027, 1, 12);
        for (LocalDate day = first; day.isBefore(first.plusDays(60)); day = day.plusDays(1)) {
            for (LocalTime time : List.of(LocalTime.of(12, 1), LocalTime.of(19, 0))) {
                clock.moveTo(day.atTime(time).atZone(BUCHAREST).toInstant());
                messenger.planAndSend(owner.shopId());
                if (jdbc.sql("""
                                SELECT EXISTS (SELECT FROM customer_messages
                                                WHERE vehicle_id = ? AND status = 'SENT' AND created_at > '2027-01-12')""").param(car).query(Boolean.class).single()) {
                    return day.toString();
                }
            }
        }
        return null;
    }

    private JsonNode itemsOf(UUID car) {
        return api.get("/vehicles/" + car + "/outlook")
                .as(owner)
                .send()
                .expect(200)
                .json()
                .get("items");
    }

    private JsonNode reachOf(UUID customer) {
        return api.get("/customers/" + customer + "/reach")
                .as(owner)
                .send()
                .expect(200)
                .json();
    }

    /** With only the papers that are given. */
    private UUID addCar(Map<String, Object> details) {
        Map<String, Object> body = with(newVehicle(), "customerId", ana);
        List.of("inspectionExpiresOn", "insuranceExpiresOn", "roadTaxExpiresOn").forEach(body::remove);
        body.putAll(details);
        return api.post("/vehicles").as(owner).json(body).send().expect(201).id();
    }
}
