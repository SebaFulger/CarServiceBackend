package com.carservice.message;

import static com.carservice.support.Bodies.newVehicle;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.common.time.SqlTime;
import com.carservice.support.ApiClient;
import com.carservice.support.Bodies;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Session;
import com.carservice.support.TestClock;
import com.carservice.support.TestShops;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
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

/**
 * The page of an appointment promises only what happens (ADR 0023). So every answer here is compared with what the jobs do
 * afterwards. It is Tuesday, 12 January 2027, 12:00 in Bucharest, unless a test says otherwise.
 */
@IntegrationTest
class AppointmentOutlookIT {

    private static final Instant NOON = Instant.parse("2027-01-12T10:00:00Z");

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private Messenger messenger;

    @Autowired
    private TestClock clock;

    @Autowired
    private JdbcClient jdbc;

    private Session owner;
    private String email;
    private UUID ana;
    private UUID car;

    @BeforeEach
    void openAShop() {
        clock.moveTo(NOON);
        jdbc.sql("DELETE FROM customer_messages WHERE status = 'WAITING' OR channel = 'SMS'")
                .update();
        owner = shops.registerOwner();
        shops.tellCustomersAbout(owner, "APPOINTMENT");
        email = Bodies.newEmail();
        ana = addCustomer(Map.of("smsConsent", false));
        car = addCar(ana);
    }

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    /** Each time what the page says before the click, then the click, and then two days with the jobs. */
    @ParameterizedTest(name = "{0} at {1}, for {2}")
    @CsvSource(
            nullValues = "-",
            value = {
                // Booked for, and told before; now in UTC; what is asked; the answer
                "REQUESTED, 2027-01-12T10:00:00Z, 2027-01-14 15:00, ifConfirmed, CONFIRMED EMAIL 2027-01-12T10:05",
                "REQUESTED, 2027-01-12T10:00:00Z, 2027-01-14 15:00, ifCancelled, NOT_TOLD",
                "REQUESTED, 2027-01-12T19:00:00Z, 2027-01-13 15:00, ifConfirmed, CONFIRMED EMAIL 2027-01-13T07:00",
                "REQUESTED, 2027-01-12T19:00:00Z, 2027-01-13 08:30, ifConfirmed, TOO_LATE",
                "REQUESTED, 2027-01-12T19:00:00Z, 2027-01-13 09:00, ifConfirmed, TOO_LATE",
                "TOLD, 2027-01-12T10:30:00Z, 2027-01-13 15:00, ifCancelled, CANCELLED EMAIL 2027-01-12T10:35",
                "TOLD, 2027-01-12T19:00:00Z, 2027-01-13 08:30, ifCancelled, TOO_LATE",
                "TOLD, 2027-01-12T10:30:00Z, 2027-01-14 15:00, now, REMINDER EMAIL 2027-01-13T08:00",
                // They have heard of it on the day before.
                "TOLD, 2027-01-12T10:30:00Z, 2027-01-13 15:00, now, -",
                "UNTOLD, 2027-01-12T10:30:00Z, 2027-01-14 15:00, now, REMINDER EMAIL 2027-01-13T08:00",
                "UNTOLD, 2027-01-12T10:30:00Z, 2027-01-13 15:00, now, REMINDER EMAIL 2027-01-12T10:30",
                "UNTOLD, 2027-01-12T19:00:00Z, 2027-01-13 09:30, now, NOT_TOLD",
                "WAITING, 2027-01-12T10:00:00Z, 2027-01-14 15:00, now, CONFIRMED EMAIL 2027-01-12T10:05",
                "WAITING, 2027-01-12T10:00:00Z, 2027-01-14 15:00, ifCancelled, NOT_TOLD"
            })
    void saysWhatTheJobsDoThen(String state, Instant now, String start, String question, @Nullable String answer) {
        UUID visit = bookAs(state, start);
        clock.moveTo(now);
        owner = shops.signIn(owner.email(), owner.password());

        JsonNode outlook = outlookOf(visit);

        assertThat(said(outlook.get(question))).isEqualTo(answer == null ? "" : answer);
        assertHappens(visit, question, outlook.get(question), start);
    }

    /** In the order of the contract. One shop where nothing stands in the way is in the test above. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "BLOCKED_BY_PLATFORM",
                "PREMIUM_NUMBER",
                "NO_CUSTOMER",
                "ARCHIVED",
                "SWITCHED_OFF",
                "STOPPED",
                "NO_CONSENT",
                "ADDRESS_REFUSED",
                "NO_MOBILE_NUMBER",
                "NO_ADDRESS",
                "LIMIT"
            })
    void saysWhyNothingWillCome(String barrier) {
        UUID visit = bookAs("REQUESTED", "2027-01-13 15:00");
        putInTheWay(barrier, visit);

        JsonNode outlook = outlookOf(visit);

        assertThat(said(outlook.get("ifConfirmed"))).isEqualTo(barrier);
        assertHappens(visit, "ifConfirmed", outlook.get("ifConfirmed"), "2027-01-13 15:00");
        if (List.of("BLOCKED_BY_PLATFORM", "PREMIUM_NUMBER").contains(barrier)) {
            assertThat(jdbc.sql("SELECT count(*) FROM customer_messages WHERE subject_id = ?")
                            .param(visit)
                            .query(Long.class)
                            .single())
                    .as("not even written down, so it can still be sent once the shop may")
                    .isZero();
        }
    }

    private void putInTheWay(String barrier, UUID visit) {
        switch (barrier) {
            case "BLOCKED_BY_PLATFORM" ->
                change("UPDATE shops SET messages_blocked_at = now() WHERE id = ?", owner.shopId());
            case "PREMIUM_NUMBER" -> change("UPDATE shops SET phone = '0900 123 456' WHERE id = ?", owner.shopId());
            case "NO_CUSTOMER" ->
                change(
                        "UPDATE appointments SET vehicle_id = NULL, customer_id = NULL, contact_name = 'Ana' WHERE id = ?",
                        visit);
            case "ARCHIVED" ->
                api.post("/customers/" + ana + "/archive").as(owner).send().expect(200);
            case "SWITCHED_OFF" -> shops.tellCustomersAbout(owner);
            case "STOPPED" -> {
                String token = messenger.sendALink(owner.shopId(), ana, car);
                api.post("/messages/link/stop").json(Bodies.link(token)).send().expect(204);
            }
            case "NO_CONSENT" -> change("UPDATE customers SET email_consent_at = NULL WHERE id = ?", ana);
            case "ADDRESS_REFUSED" -> insertSent("EMAIL", "FAILED", "ADDRESS_REFUSED", email, 1, 0);
            case "NO_MOBILE_NUMBER" ->
                change(
                        "UPDATE customers SET email_consent_at = NULL, sms_consent_at = now(), phone = '0264 123 456' WHERE id = ?",
                        ana);
            case "NO_ADDRESS" -> change("UPDATE customers SET email = NULL WHERE id = ?", ana);
            case "LIMIT" -> {
                for (int i = 0; i < 5; i++) {
                    insertSent("EMAIL", "SENT", null, email, 1, 0);
                }
            }
            default -> throw new AssertionError(barrier);
        }
    }

    /** What is over the limit of today does not matter for a reminder that leaves on another day. */
    @Test
    void remindsOnAnotherDayIfTheShopHasNoRoomToday() {
        for (int i = 0; i < 30; i++) {
            insertSent("EMAIL", "SENT", null, Bodies.newEmail(), 1, 0);
        }
        UUID visit = bookAs("REQUESTED", "2027-01-14 15:00");

        JsonNode confirmed = outlookOf(visit).get("ifConfirmed");

        assertThat(said(confirmed)).isEqualTo("REMINDER EMAIL 2027-01-13T08:00");
        assertHappens(visit, "ifConfirmed", confirmed, "2027-01-14 15:00");
    }

    /** An SMS costs money. Whoever has agreed to nothing else has to be called once the month is used up. */
    @ParameterizedTest
    @CsvSource({
        "true, CONFIRMED EMAIL 2027-01-12T10:05, CONFIRMED SMS 2027-01-12T10:05",
        "false, LIMIT, CONFIRMED SMS 2027-01-12T10:05"
    })
    void knowsHowManySmsAreLeftThisMonth(boolean emailConsent, String usedUp, String withRoom) {
        ana = addCustomer(Map.of(
                "phone",
                Bodies.newPhone(),
                "preferredChannel",
                "SMS",
                "smsConsent",
                true,
                "emailConsent",
                emailConsent));
        car = addCar(ana);
        UUID visit = bookAs("REQUESTED", "2027-01-13 15:00");
        assertThat(said(outlookOf(visit).get("ifConfirmed"))).isEqualTo(withRoom);
        insertSent("SMS", "SENT", null, "+40700000999", 1, 100);

        JsonNode confirmed = outlookOf(visit).get("ifConfirmed");

        assertThat(said(confirmed)).isEqualTo(usedUp);
        assertHappens(visit, "ifConfirmed", confirmed, "2027-01-13 15:00");
    }

    /** At 21:00, from 08:30 to the afternoon. The new time helps, and still somebody has to call about the old one. */
    @Test
    void asksForACallNextToAMessageThatComesAfterTheTimeTheyCountOn() {
        UUID visit = bookAs("TOLD", "2027-01-13 08:30");
        clock.moveTo(Instant.parse("2027-01-12T19:00:00Z"));
        owner = shops.signIn(owner.email(), owner.password());
        save(visit, "2027-01-13 15:00", "CONFIRMED");

        JsonNode outlook = outlookOf(visit);

        assertThat(said(outlook.get("now"))).isEqualTo("MOVED EMAIL 2027-01-13T07:00 TOO_LATE");
        assertThat(outlook.get("announced")).hasToString("{\"day\":\"2027-01-13\",\"startTime\":\"08:30\"}");
        assertHappens(visit, "now", outlook.get("now"), "2027-01-13 15:00");
    }

    /** The first planning after a restore notes what is due and sends it to nobody. What is due only later still comes. */
    @ParameterizedTest
    @CsvSource({"2027-01-13 15:00, NOT_TOLD", "2027-01-14 15:00, REMINDER EMAIL 2027-01-13T08:00"})
    void promisesNoReminderThatIsDueWhileTheShopIsHeld(String start, String answer) {
        UUID visit = bookAs("UNTOLD", start);
        change("UPDATE shop_settings SET messages_held = true WHERE shop_id = ?", owner.shopId());

        JsonNode now = outlookOf(visit).get("now");

        assertThat(said(now)).isEqualTo(answer);
        assertHappens(visit, "now", now, start);
    }

    /** They may have got it. A reminder follows all the same, perhaps for the second time. */
    @Test
    void doubtsWhatNobodyHasAnswered() {
        UUID visit = bookAs("TOLD", "2027-01-14 15:00");
        change("UPDATE customer_messages SET status = 'UNKNOWN' WHERE subject_id = ?", visit);

        JsonNode outlook = outlookOf(visit);

        assertThat(said(outlook.get("now"))).isEqualTo("REMINDER EMAIL 2027-01-13T08:00 NO_ANSWER");
        assertThat(outlook.has("announced")).isTrue();

        // Without consent nothing follows, and the doubt stays.
        change("UPDATE customers SET email_consent_at = NULL WHERE id = ?", ana);
        assertThat(said(outlookOf(visit).get("now"))).isEqualTo("NO_ANSWER");
        change("UPDATE customer_messages SET status = 'SENT' WHERE subject_id = ?", visit);
        assertThat(said(outlookOf(visit).get("now"))).isEmpty();
    }

    /** From what has left, because the appointment itself does not say whether anybody was told. */
    @Test
    void knowsWhetherACancellationHasArrived() {
        UUID visit = bookAs("TOLD", "2027-01-14 15:00");
        save(visit, "2027-01-14 15:00", "CANCELLED");
        assertThat(said(outlookOf(visit).get("now"))).isEqualTo("CANCELLED EMAIL 2027-01-12T10:11");

        later(Duration.ofMinutes(6));

        JsonNode outlook = outlookOf(visit);
        assertThat(said(outlook.get("now"))).isEmpty();
        assertThat(outlook.has("announced") || outlook.has("ifCancelled") || outlook.has("ifConfirmed"))
                .isFalse();
        change("UPDATE customer_messages SET status = 'UNKNOWN' WHERE subject_id = ?", visit);
        assertThat(said(outlookOf(visit).get("now"))).isEqualTo("NO_ANSWER");

        // And promised again, they have to hear of it.
        save(visit, "2027-01-14 15:00", "CONFIRMED");
        later(Duration.ofMinutes(6));
        save(visit, "2027-01-14 15:00", "CANCELLED");
        change("UPDATE customer_messages SET status = 'SKIPPED' WHERE subject_id = ? AND status = 'WAITING'", visit);
        assertThat(said(outlookOf(visit).get("now"))).isEqualTo("NOT_TOLD");
    }

    /** They count on it until the day is over, and nothing is sent to them. */
    @Test
    void namesWhoHadItBeforeAndStillCountsOnIt() {
        UUID visit = bookAs("TOLD", "2027-01-14 15:00");
        assertThat(former(visit)).isEmpty();
        save(visit, "2027-01-13 11:00", "CONFIRMED");
        later(Duration.ofMinutes(6));
        UUID first = car;
        UUID dan = addCustomer(Map.of("email", Bodies.newEmail(), "name", "Dan Rus", "smsConsent", false));
        car = addCar(dan);
        save(visit, "2027-01-15 11:00", "CONFIRMED");

        // The day that they were told last, and not the first one.
        assertThat(former(visit)).containsExactly("Ana Pop 0700 000 102 2027-01-13");
        JsonNode outlook = outlookOf(visit);
        assertThat(outlook.has("announced")).isFalse();
        assertThat(said(outlook.get("now"))).startsWith("CONFIRMED EMAIL");
        later(Duration.ofMinutes(6));
        assertThat(sentTo(ana)).isEqualTo(2);

        // Back to the first, the second has to be told.
        UUID second = car;
        car = first;
        save(visit, "2027-01-15 11:00", "CONFIRMED");
        assertThat(former(visit)).containsExactly("Dan Rus 0700 000 102 2027-01-15");
        car = second;
        save(visit, "2027-01-15 11:00", "CANCELLED");
        assertThat(former(visit)).containsExactly("Ana Pop 0700 000 102 2027-01-13");

        clock.moveTo(Instant.parse("2027-01-13T21:59:00Z"));
        owner = shops.signIn(owner.email(), owner.password());
        assertThat(former(visit)).hasSize(1);
        clock.moveTo(Instant.parse("2027-01-13T22:01:00Z"));
        assertThat(former(visit)).isEmpty();
    }

    @Test
    void namesNobodyWhoKnowsThatItIsCancelledOrWasErased() {
        UUID visit = bookAs("TOLD", "2027-01-14 15:00");
        save(visit, "2027-01-14 15:00", "CANCELLED");
        later(Duration.ofMinutes(6));
        UUID dan = addCustomer(Map.of("email", Bodies.newEmail(), "name", "Dan Rus", "smsConsent", false));
        car = addCar(dan);
        save(visit, "2027-01-14 15:00", "CONFIRMED");
        later(Duration.ofMinutes(6));
        assertThat(former(visit)).isEmpty();

        UUID third = addCustomer(Map.of("email", Bodies.newEmail(), "name", "Ion Pop", "smsConsent", false));
        car = addCar(third);
        save(visit, "2027-01-14 15:00", "CONFIRMED");
        assertThat(former(visit)).hasSize(1);
        shops.eraseCustomer(owner, dan);
        assertThat(former(visit)).isEmpty();
    }

    /** The one before has heard of it on the day before. That is no reason to leave out the one who has it now. */
    @Test
    void remindsTheCustomerOfNowWhateverTheOneBeforeHasHeard() {
        UUID visit = bookAs("TOLD", "2027-01-13 15:00");
        UUID dan = addCustomer(Map.of("email", Bodies.newEmail(), "smsConsent", false));
        car = addCar(dan);
        save(visit, "2027-01-13 15:00", "CONFIRMED");
        change("UPDATE customer_messages SET status = 'SKIPPED' WHERE subject_id = ? AND status = 'WAITING'", visit);

        JsonNode now = outlookOf(visit).get("now");

        assertThat(said(now)).startsWith("REMINDER EMAIL 2027-01-12T10:");
        messenger.planAndSend(owner.shopId());
        assertThat(sentTo(dan)).isOne();
    }

    @ParameterizedTest
    @ValueSource(strings = {"IN_SHOP", "DONE", "NO_SHOW"})
    void hasNothingToSayOnceTheyAreHereOrItIsOver(String status) {
        UUID visit = bookAs("TOLD", "2027-01-14 15:00");
        save(visit, "2027-01-14 15:00", status);

        JsonNode outlook = outlookOf(visit);

        assertThat(said(outlook.get("now"))).isEmpty();
        assertThat(outlook.has("ifConfirmed") || outlook.has("ifCancelled")).isFalse();
    }

    @Test
    void hasNothingToSayOfThePast() {
        UUID asked = bookAs("REQUESTED", "2027-01-12 13:00");
        UUID told = bookAs("TOLD", "2027-01-12 14:00");
        clock.moveTo(Instant.parse("2027-01-12T12:00:00Z"));
        owner = shops.signIn(owner.email(), owner.password());

        for (UUID visit : List.of(asked, told)) {
            JsonNode outlook = outlookOf(visit);
            assertThat(said(outlook.get("now"))).isEmpty();
            assertThat(outlook.has("ifConfirmed") || outlook.has("ifCancelled")).isFalse();
        }
    }

    /**
     * Does what was asked about, lets the jobs run every quarter of an hour until the appointment begins, and compares the first
     * message that leaves with the one that was promised.
     */
    private void assertHappens(UUID visit, String question, JsonNode promised, String start) {
        long before = jdbc.sql("SELECT count(*) FROM customer_messages WHERE subject_id = ? AND status = 'SENT'")
                .param(visit)
                .query(Long.class)
                .single();
        if (question.equals("ifConfirmed")) {
            save(visit, start, "CONFIRMED");
        } else if (question.equals("ifCancelled")) {
            save(visit, start, "CANCELLED");
        }
        if (!question.equals("now") && promised.has("message")) {
            assertThat(said(outlookOf(visit).get("now"))).isEqualTo(said(promised));
        }
        Instant end = startOf(start);
        String left = "";
        for (Instant at = clock.instant(); at.isBefore(end) && left.isEmpty(); at = at.plus(Duration.ofMinutes(15))) {
            clock.moveTo(at);
            messenger.planAndSend(owner.shopId());
            left = jdbc.sql("""
                            SELECT CASE WHEN kind = 'APPOINTMENT_REMINDER' THEN 'REMINDER'
                                        WHEN occasion LIKE '%/CANCELLED' THEN 'CANCELLED' ELSE 'NOTICE' END || ' ' || channel
                              FROM customer_messages WHERE subject_id = ? AND status = 'SENT'
                             ORDER BY sent_at, id OFFSET ? LIMIT 1""")
                    .params(visit, before)
                    .query(String.class)
                    .optional()
                    .orElse("");
            if (!left.isEmpty()) {
                Instant promisedAt =
                        Instant.parse(promised.get("message").get("at").stringValue());
                assertThat(clock.instant())
                        .isBetween(promisedAt.minusSeconds(1), promisedAt.plus(Duration.ofMinutes(16)));
            }
        }
        assertThat(left).isEqualTo(promised.has("message") ? kindOf(promised.get("message")) : "");
    }

    private static String kindOf(JsonNode message) {
        String news = message.get("news").stringValue();
        return (List.of("REMINDER", "CANCELLED").contains(news) ? news : "NOTICE") + " "
                + message.get("channel").stringValue();
    }

    /** Such as CONFIRMED EMAIL 2027-01-12T10:05 TOO_LATE, with what is there. */
    private static String said(JsonNode outlook) {
        String message = outlook.has("message")
                ? outlook.get("message").get("news").stringValue() + " "
                        + outlook.get("message").get("channel").stringValue() + " "
                        + outlook.get("message").get("at").stringValue().substring(0, "2027-01-12T10:05".length())
                : "";
        String barrier = outlook.has("barrier") ? outlook.get("barrier").stringValue() : "";
        return (message + " " + barrier).strip();
    }

    private UUID bookAs(String state, String start) {
        UUID visit = api.post("/appointments")
                .as(owner)
                .json(visit(start, state.equals("REQUESTED") ? "REQUESTED" : "CONFIRMED"))
                .send()
                .expect(201)
                .id();
        if (state.equals("TOLD")) {
            clock.advance(Duration.ofMinutes(6));
            messenger.send();
        } else if (state.equals("UNTOLD")) {
            // As if the shop had switched its messages on only after this.
            change("DELETE FROM customer_messages WHERE subject_id = ?", visit);
        }
        return visit;
    }

    private void save(UUID visit, String start, String status) {
        int version = api.get("/appointments/" + visit)
                .as(owner)
                .send()
                .json()
                .get("version")
                .intValue();
        Map<String, Object> body = visit(start, status);
        if (jdbc.sql("SELECT customer_id IS NULL FROM appointments WHERE id = ?")
                .param(visit)
                .query(Boolean.class)
                .single()) {
            body.remove("vehicleId");
            body.put("contactName", "Ana");
        }
        api.put("/appointments/" + visit)
                .as(owner)
                .json(with(body, "version", version))
                .send()
                .expect(200);
    }

    private Map<String, Object> visit(String start, String status) {
        String[] dayAndTime = start.split(" ");
        return new HashMap<>(Map.of(
                "day",
                dayAndTime[0],
                "startTime",
                dayAndTime[1],
                "endTime",
                dayAndTime[1].substring(0, 2) + ":45",
                "status",
                status,
                "vehicleId",
                car));
    }

    private static Instant startOf(String start) {
        return LocalDateTime.parse(start.replace(' ', 'T'))
                .atZone(ZoneId.of("Europe/Bucharest"))
                .toInstant();
    }

    private JsonNode outlookOf(UUID visit) {
        return api.get("/appointments/" + visit + "/outlook")
                .as(owner)
                .send()
                .expect(200)
                .json();
    }

    private List<String> former(UUID visit) {
        List<String> found = new ArrayList<>();
        outlookOf(visit)
                .get("formerCustomers")
                .forEach(former -> found.add(former.get("customer").get("name").stringValue() + " "
                        + former.get("customer").get("phone").stringValue() + " "
                        + former.get("day").stringValue()));
        return found;
    }

    private long sentTo(UUID customer) {
        return jdbc.sql("SELECT count(*) FROM customer_messages WHERE customer_id = ? AND status = 'SENT'")
                .param(customer)
                .query(Long.class)
                .single();
    }

    private void later(Duration time) {
        clock.advance(time);
        messenger.send();
        owner = shops.signIn(owner.email(), owner.password());
    }

    private void change(String statement, UUID id) {
        jdbc.sql(statement).param(id).update();
    }

    private void insertSent(
            String channel, String status, @Nullable String reason, String recipient, int attempts, int parts) {
        jdbc.sql("""
                        INSERT INTO customer_messages (id, shop_id, customer_id, vehicle_id, kind, subject_id, occasion, about_on,
                            channel, recipient, status, reason, due_at, expires_at, attempts, parts, created_at)
                        SELECT gen_random_uuid(), ?, ?, ?, 'INSPECTION', ?, left(gen_random_uuid()::text, 30), '2027-01-12', ?, ?, ?, ?,
                               at, at, ?, ?, at
                          FROM (SELECT ?::timestamptz AS at) AS moment""")
                .params(
                        owner.shopId(),
                        ana,
                        car,
                        car,
                        channel,
                        recipient,
                        status,
                        reason,
                        attempts,
                        parts,
                        SqlTime.utc(clock.instant().minus(1, ChronoUnit.HOURS)))
                .update();
    }

    private UUID addCustomer(Map<String, Object> details) {
        Map<String, Object> body = with(Bodies.newCustomer(), "email", email);
        body.putAll(details);
        return api.post("/customers").as(owner).json(body).send().expect(201).id();
    }

    private UUID addCar(UUID customer) {
        return api.post("/vehicles")
                .as(owner)
                .json(with(newVehicle(), "customerId", customer))
                .send()
                .expect(201)
                .id();
    }
}
