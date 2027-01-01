package com.carservice.message;

import static com.carservice.support.Bodies.newVehicle;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.Bodies;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Mailbox;
import com.carservice.support.Race;
import com.carservice.support.Session;
import com.carservice.support.SharedPostgres;
import com.carservice.support.ShopRows;
import com.carservice.support.TestClock;
import com.carservice.support.TestShops;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/** What the shop sees of it: the log, the list of whom to call, and calls. It is Tuesday, 12 January 2027, 10:00. */
@IntegrationTest
class MessageLogIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private Messenger messenger;

    @Autowired
    private Mailbox mailbox;

    @Autowired
    private ShopRows rows;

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
        clock.moveTo(Instant.parse("2027-01-12T08:00:00Z"));
        owner = shops.registerOwner();
        shops.tellCustomersAbout(owner, "INSPECTION", "INSURANCE", "ROAD_TAX", "MAINTENANCE");
        email = Bodies.newEmail();
        ana = shops.addCustomerWithEmail(owner, email);
        car = addCar("CJ 12 STF", ana, Map.of("inspectionExpiresOn", "2027-02-11"));
    }

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @Test
    void showsAMessageFromTheMomentItIsPlanned() {
        clock.moveTo(Instant.parse("2027-01-12T07:00:00Z"));
        messenger.planFor(owner.shopId());
        JsonNode waiting = messages("").getFirst();
        assertThat(waiting.propertyNames())
                .containsExactly("id", "kind", "aboutOn", "channel", "status", "vehicle", "createdAt", "dueAt");
        assertThat(waiting.get("dueAt").stringValue()).isEqualTo("2027-01-12T08:00:00Z");

        clock.moveTo(Instant.parse("2027-01-12T08:00:00Z"));
        messenger.send();
        JsonNode sent = messages("").getFirst();
        assertThat(sent.propertyNames())
                .containsExactly(
                        "id", "kind", "aboutOn", "channel", "status", "vehicle", "recipient", "createdAt", "sentAt");
        assertThat(sent.get("kind").stringValue()).isEqualTo("INSPECTION");
        assertThat(sent.get("aboutOn").stringValue()).isEqualTo("2027-02-11");
        assertThat(sent.get("channel").stringValue()).isEqualTo("EMAIL");
        assertThat(sent.get("status").stringValue()).isEqualTo("SENT");
        assertThat(sent.get("vehicle").get("licensePlate").stringValue()).isEqualTo("CJ12STF");
        assertThat(sent.get("recipient").stringValue()).isEqualTo(email);
        assertThat(sent.get("sentAt").stringValue()).startsWith("2027-01-12T08:00:0");
    }

    @Test
    void filtersAndGoesOnWithoutAVehicleOrATemplateThatIsGone() {
        UUID oil = addTemplate("Ulei", 12);
        done(car, oil, "2026-01-20");
        UUID dan = shops.addCustomerWithEmail(owner, Bodies.newEmail());
        addCar("CJ 13 STF", dan, Map.of("inspectionExpiresOn", "2027-02-11"));
        messenger.planAndSend(owner.shopId());

        assertThat(messages("")).hasSize(3);
        assertThat(messages("?customerId=" + ana)).hasSize(2);
        assertThat(messages("?customerId=" + ana + "&status=WAITING")).isEmpty();
        assertThat(messages("?status=SENT")).hasSize(3);
        assertThat(messages("?customerId=" + UUID.randomUUID())).isEmpty();
        assertThat(messages("?appointmentId=" + car)).isEmpty();
        assertThat(messages("?vehicleId=" + car)).hasSize(2);
        assertThat(messages("?vehicleId=" + car + "&customerId=" + dan)).isEmpty();
        assertThat(messages("?vehicleId=" + UUID.randomUUID())).isEmpty();
        assertThat(messages("?size=2&page=1")).hasSize(1);
        assertThat(messages("?customerId=" + ana).stream().filter(each -> each.has("jobTemplate")))
                .singleElement()
                .satisfies(each -> assertThat(each.get("jobTemplate").toString())
                        .isEqualTo("{\"id\":\"" + oil + "\",\"name\":\"Ulei\"}"));

        api.delete("/job-templates/" + oil).as(owner).send().expect(204);
        api.delete("/vehicles/" + car).as(owner).send().expect(204);
        assertThat(messages("?customerId=" + ana))
                .hasSize(2)
                .noneMatch(each -> each.has("jobTemplate") || each.has("vehicle"));
        api.get("/messages?status=ANA").as(owner).send().expectError(400, "VALIDATION_FAILED", "status INVALID_VALUE");
    }

    @Test
    void findsWhatAFormerOwnerOfTheVehicleWasTold() {
        messenger.planAndSend(owner.shopId());
        String buyer = Bodies.newEmail();
        api.put("/vehicles/" + car + "/customer")
                .as(owner)
                .json(Bodies.ownerChange(shops.addCustomerWithEmail(owner, buyer), "TRANSFER", 0))
                .send()
                .expect(200);
        messenger.planAndSend(owner.shopId());

        assertThat(messages("?vehicleId=" + car))
                .extracting(each -> each.get("recipient").stringValue())
                .containsExactly(buyer, email);
    }

    /** What nobody can be sure of is for the phone. */
    @Test
    void listsWhomToCall() {
        UUID half = addCar(
                "CJ 13 STF",
                shops.addCustomerWithEmail(owner, Bodies.newEmail()),
                Map.of("inspectionExpiresOn", "2027-02-11", "insuranceExpiresOn", "2027-01-25"));
        UUID silent =
                addCar("CJ 14 STF", shops.addCustomer(owner, "Dan Rus"), Map.of("roadTaxExpiresOn", "2027-01-20"));
        assertThat(due("")).containsExactly(silent, half, car);
        assertThat(due("?told=false")).containsExactly(silent, half, car);
        assertThat(due("?told=true")).isEmpty();

        messenger.planAndSend(owner.shopId());

        // The insurance of the second is due in 13 days, in the gap between two messages.
        assertThat(due("")).containsExactly(silent, half, car);
        assertThat(due("?told=false")).containsExactly(silent, half);
        assertThat(due("?told=true")).containsExactly(car);
        assertThat(callsOfToday()).isEqualTo(2);
        assertThat(told(car)).startsWith("{\"channel\":\"EMAIL\",\"status\":\"SENT\",\"at\":\"2027-01-12T08:00:0");

        for (String status : List.of("UNKNOWN", "FAILED", "SKIPPED")) {
            jdbc.sql("UPDATE customer_messages SET status = ? WHERE vehicle_id = ?")
                    .params(status, car)
                    .update();
            assertThat(due("?told=true")).as(status).isEmpty();
            assertThat(callsOfToday()).as(status).isEqualTo(3);
        }
        assertThat(told(car)).isNull();
        jdbc.sql("UPDATE customer_messages SET status = 'UNKNOWN' WHERE vehicle_id = ?")
                .param(car)
                .update();
        assertThat(told(car)).contains("\"status\":\"UNKNOWN\"");
        api.get("/reminders?told=perhaps")
                .as(owner)
                .send()
                .expectError(400, "VALIDATION_FAILED", "told INVALID_FORMAT");
    }

    /** The second message about a paper may be lost. They have heard of it by the first. */
    @Test
    void countsOnTheMessageThatHasArrived() {
        messenger.planAndSend(owner.shopId());
        clock.moveTo(Instant.parse("2027-02-04T08:00:00Z"));
        messenger.planAndSend(owner.shopId());
        jdbc.sql("UPDATE customer_messages SET status = 'UNKNOWN' WHERE vehicle_id = ? AND occasion = '2027-02-11/7'")
                .param(car)
                .update();
        owner = shops.signIn(owner.email(), owner.password());

        assertThat(due("?told=true")).containsExactly(car);
        assertThat(told(car)).startsWith("{\"channel\":\"EMAIL\",\"status\":\"SENT\",\"at\":\"2027-01-12T08:00:0");
    }

    @Test
    void notesACallAboutAllThatIsDueAndSendsNothingAboutItAfterwards() {
        UUID oil = addTemplate("Ulei", 12);
        done(car, oil, "2026-01-20");
        messenger.planFor(owner.shopId());
        assertThat(messages("?status=WAITING")).hasSize(2);
        Session mechanic = shops.addColleague(owner, "MECHANIC");

        assertThat(Race.of(
                        5,
                        () -> api.post("/vehicles/" + car + "/told")
                                .as(mechanic)
                                .send()))
                .allSatisfy(answer -> answer.expect(204));

        List<JsonNode> calls = messages("?status=SENT");
        assertThat(calls).hasSize(2);
        assertThat(calls.getFirst().propertyNames()).contains("by").doesNotContain("recipient");
        assertThat(calls.getFirst().get("channel").stringValue()).isEqualTo("PHONE");
        assertThat(calls.getFirst().get("by").get("id").stringValue())
                .isEqualTo(mechanic.userId().toString());
        assertThat(messages("?status=SKIPPED"))
                .hasSize(2)
                .allMatch(each -> each.get("reason").stringValue().equals("CHANGED"));
        assertThat(due("?told=false")).isEmpty();
        assertThat(told(car)).contains("\"channel\":\"PHONE\"");
        List<String> before = rows.of(owner.shopId());
        api.post("/vehicles/" + car + "/told").as(owner).send().expect(204);
        assertThat(rows.of(owner.shopId())).isEqualTo(before);

        for (String day : List.of("2027-01-12", "2027-01-13", "2027-02-04", "2027-02-11")) {
            clock.moveTo(Instant.parse(day + "T08:30:00Z"));
            messenger.planAndSend(owner.shopId());
        }
        assertThat(mailbox.unopened(email)).isEmpty();
    }

    @Test
    void notesAThousandCallsInADayAtMost() {
        jdbc.sql("""
                        INSERT INTO customer_messages (id, shop_id, kind, channel, status, due_at, expires_at, attempts, parts,
                                                       created_at)
                        SELECT gen_random_uuid(), ?, 'INSPECTION', 'PHONE', 'SENT', now(), now(), 0, 0,
                               timestamptz '2027-01-11T09:00:00Z' + i * interval '1 second'
                          FROM generate_series(0, 998) AS i""").param(owner.shopId()).update();
        api.post("/vehicles/" + car + "/told").as(owner).send().expect(204);
        UUID next = addCar("CJ 13 STF", ana, Map.of("inspectionExpiresOn", "2027-02-11"));

        ApiResponse refused =
                api.post("/vehicles/" + next + "/told").as(owner).send().expectError(429, "RATE_LIMITED");

        // The oldest of the thousand is from yesterday at 9:00 in UTC, and it is 8:00.
        assertThat(Integer.parseInt(refused.header("Retry-After"))).isBetween(3_580, 3_600);
        // Noted already, so there is nothing to add.
        api.post("/vehicles/" + car + "/told").as(owner).send().expect(204);
        clock.moveTo(Instant.parse("2027-01-12T09:00:01Z"));
        owner = shops.signIn(owner.email(), owner.password());
        api.post("/vehicles/" + next + "/told").as(owner).send().expect(204);
    }

    /** They moved the day again and again. Only what was said about the day of now counts. */
    @Test
    void knowsNothingOfADayThatWasChanged() {
        api.post("/vehicles/" + car + "/told").as(owner).send().expect(204);
        assertThat(due("?told=true")).containsExactly(car);

        jdbc.sql("UPDATE vehicles SET inspection_expires_on = '2027-02-10' WHERE id = ?")
                .param(car)
                .update();
        assertThat(due("?told=false")).containsExactly(car);
        messenger.planAndSend(owner.shopId());
        assertThat(mailbox.unopened(email)).hasSize(1);
    }

    /** A call after a message that may be lost is what the list is for. */
    @Test
    void notesACallAfterAMessage() {
        messenger.planAndSend(owner.shopId());

        api.post("/vehicles/" + car + "/told").as(owner).send().expect(204);

        assertThat(messages("?customerId=" + ana))
                .extracting(each -> each.get("channel").stringValue())
                .containsExactly("PHONE", "EMAIL");
        clock.moveTo(Instant.parse("2027-02-04T08:00:00Z"));
        messenger.planAndSend(owner.shopId());
        assertThat(mailbox.unopened(email)).hasSize(1);
    }

    @Test
    void notesNothingAboutAVehicleWithoutAnythingDueOrAnybodyToCall() {
        UUID nobodys = addCar("CJ 13 STF", null, Map.of("inspectionExpiresOn", "2027-02-11"));
        UUID fine = addCar("CJ 14 STF", ana, Map.of("inspectionExpiresOn", "2027-06-11"));

        api.post("/vehicles/" + nobodys + "/told").as(owner).send().expect(204);
        api.post("/vehicles/" + fine + "/told").as(owner).send().expect(204);

        assertThat(messages("")).isEmpty();
        api.post("/vehicles/" + UUID.randomUUID() + "/told").as(owner).send().expectError(404, "VEHICLE_NOT_FOUND");
    }

    /** Neither name, address, plate nor token, and what the shop has sent is still counted. */
    @Test
    void leavesNothingThatLeadsToAnErasedCustomer() {
        messenger.planAndSend(owner.shopId());
        String token = mailbox.nextToken(email);
        api.post("/vehicles/" + car + "/told").as(owner).send().expect(204);
        jdbc.sql("UPDATE customer_messages SET parts = 2, channel = 'SMS' WHERE vehicle_id = ? AND channel = 'EMAIL'")
                .param(car)
                .update();
        String hash = LinkToken.hash(token);
        assertThat(SharedPostgres.dump()).contains(email, hash).doesNotContain(token);

        shops.eraseCustomer(owner, ana);

        assertThat(SharedPostgres.dump()).doesNotContain(email, hash, token, ana.toString() + "\t" + car);
        assertThat(messages("")).isEmpty();
        assertThat(jdbc.sql("""
                                SELECT concat_ws(' ', kind, status, parts,
                                                 num_nonnulls(customer_id, vehicle_id, subject_id, occasion, about_on, recipient,
                                                              link_hash, created_by))
                                  FROM customer_messages WHERE shop_id = ? ORDER BY parts""").param(owner.shopId()).query(String.class).list())
                .containsExactly("INSPECTION SENT 0 0", "INSPECTION SENT 2 0");
    }

    @Test
    void isInTheExportOfTheCustomer() {
        api.post("/appointments")
                .as(owner)
                .json(with(with(Bodies.newAppointment(), "vehicleId", car), "day", "2027-01-19"))
                .send()
                .expect(201);
        api.post("/appointments")
                .as(owner)
                .json(with(Bodies.newAppointment(), "day", "2027-01-20"))
                .send()
                .expect(201);
        UUID dan = shops.addCustomerWithEmail(owner, Bodies.newEmail());
        addCar("CJ 13 STF", dan, Map.of("inspectionExpiresOn", "2027-02-11"));
        messenger.planAndSend(owner.shopId());

        JsonNode export = api.get("/customers/" + ana + "/export")
                .as(owner)
                .send()
                .expect(200)
                .json();

        assertThat(list(export.get("messages")))
                .isEqualTo(messages("?customerId=" + ana))
                .hasSize(1);
        assertThat(list(export.get("appointments")))
                .singleElement()
                .satisfies(visit -> assertThat(visit.get("day").stringValue()).isEqualTo("2027-01-19"));
    }

    private UUID addCar(String plate, UUID customer, Map<String, Object> papers) {
        Map<String, Object> body = new HashMap<>(newVehicle());
        List.of("inspectionExpiresOn", "insuranceExpiresOn", "roadTaxExpiresOn").forEach(body::remove);
        body.putAll(papers);
        return api.post("/vehicles")
                .as(owner)
                .json(with(with(body, "licensePlate", plate), "customerId", customer))
                .send()
                .expect(201)
                .id();
    }

    private UUID addTemplate(String name, int months) {
        return api.post("/job-templates")
                .as(owner)
                .json(Map.of(
                        "name",
                        name,
                        "description",
                        name,
                        "lines",
                        List.of(),
                        "maintenance",
                        Map.of("intervalMonths", months)))
                .send()
                .expect(201)
                .id();
    }

    private void done(UUID vehicle, UUID template, String day) {
        api.put("/vehicles/" + vehicle + "/maintenance/" + template)
                .as(owner)
                .json(Map.of("doneOn", day))
                .send()
                .expect(200);
    }

    private List<JsonNode> messages(String filter) {
        owner = shops.signIn(owner.email(), owner.password());
        return list(api.get("/messages" + filter)
                .as(owner)
                .send()
                .expect(200)
                .json()
                .get("items"));
    }

    private ApiResponse reminders(String filter) {
        return api.get("/reminders" + filter).as(owner).send().expect(200);
    }

    private List<UUID> due(String filter) {
        return list(reminders(filter).json().get("items")).stream()
                .map(item -> UUID.fromString(item.get("vehicle").get("id").stringValue()))
                .toList();
    }

    /** What the list says about the first thing that this vehicle needs, or null. */
    private String told(UUID vehicle) {
        return list(reminders("").json().get("items")).stream()
                .filter(item -> item.get("vehicle").get("id").stringValue().equals(vehicle.toString()))
                .map(item -> item.get("due").get(0))
                .filter(due -> due.has("told"))
                .map(due -> due.get("told").toString())
                .findFirst()
                .orElse(null);
    }

    private int callsOfToday() {
        return api.get("/today")
                .as(owner)
                .send()
                .expect(200)
                .json()
                .get("vehiclesToCall")
                .intValue();
    }

    private static List<JsonNode> list(JsonNode items) {
        return StreamSupport.stream(items.spliterator(), false).toList();
    }
}
