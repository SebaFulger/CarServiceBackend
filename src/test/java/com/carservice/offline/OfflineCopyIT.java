package com.carservice.offline;

import static com.carservice.support.Bodies.customerChange;
import static com.carservice.support.Bodies.newWork;
import static com.carservice.support.Bodies.ownerChange;
import static com.carservice.support.Bodies.templateChange;
import static com.carservice.support.Bodies.vehicleChange;
import static com.carservice.support.Bodies.with;
import static com.carservice.support.Bodies.workChange;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiClient.Call;
import com.carservice.support.ApiResponse;
import com.carservice.support.Bodies;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Session;
import com.carservice.support.TestClock;
import com.carservice.support.TestShops;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.StreamSupport;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

@IntegrationTest
class OfflineCopyIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private TestClock clock;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private DataSource dataSource;

    private Session owner;
    private Session mechanic;
    private UUID customer;
    private UUID car;
    private UUID work;
    private UUID template;

    @BeforeEach
    void openAShopWithWork() {
        owner = shops.registerOwner();
        mechanic = shops.addColleague(owner, "MECHANIC");
        customer = shops.addCustomer(owner, "Ana Pop");
        car = shops.addVehicle(owner, customer);
        work = addWork("IN_PROGRESS", LocalDate.of(2026, 1, 15));
        template = shops.addTemplate(owner);
    }

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    /** A page of the app looks the same with a signal and without one. */
    @Test
    void hasEverythingAsItsOwnPageHasIt() {
        JsonNode copy = copy();

        assertThat(copy.propertyNames())
                .containsExactlyInAnyOrder("complete", "vehicles", "serviceRecords", "jobTemplates", "appointments");
        assertThat(copy.get("complete").booleanValue()).isTrue();
        assertThat(copy.get("vehicles")).containsExactly(get("/vehicles/" + car));
        assertThat(copy.get("serviceRecords")).containsExactly(get("/service-records/" + work));
        assertThat(copy.get("jobTemplates")).containsExactly(get("/job-templates/" + template));
        assertThat(copy.get("serviceRecords").get(0).get("lines")).hasSize(2);
    }

    @Test
    void hasOpenWorkOfAnyAgeAndTheRestOfTheLastThirtyDays() {
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.of("Europe/Bucharest")));
        UUID draft = addWork("DRAFT", LocalDate.of(2020, 1, 1));
        UUID recent = addWork("DONE", today.minusDays(30));
        UUID invoiced = addWork("INVOICED", today);
        addWork("DONE", today.minusDays(31));

        assertThat(idsIn(copy(), "serviceRecords")).containsExactly(invoiced, recent, work, draft);
    }

    /** Of the shop, whose day began two hours before the one in UTC. */
    @Test
    void hasTheAppointmentsOfTodayAndTheNextThreeDays() {
        clock.moveTo(Instant.parse("2027-01-11T21:00:00Z"));
        owner = shops.signIn(owner.email(), owner.password());
        UUID late = book("2027-01-14", "23:00", "23:59");
        UUID early = book("2027-01-11", "00:00", "00:30");
        book("2027-01-15", "00:00", "00:30");

        ApiResponse monday = ask(owner).send().expect(200);
        assertThat(monday.json().get("appointments"))
                .containsExactly(get("/appointments/" + early), get("/appointments/" + late));

        // An hour later it is Tuesday there. Nobody has changed anything.
        clock.moveTo(Instant.parse("2027-01-11T22:00:00Z"));
        owner = shops.signIn(owner.email(), owner.password());
        ApiResponse tuesday =
                ask(owner).header("If-None-Match", monday.header("ETag")).send().expect(200);
        assertThat(tuesday.json().get("appointments"))
                .extracting(visit -> visit.get("day").stringValue())
                .containsExactly("2027-01-14", "2027-01-15");
    }

    @Test
    void noticesEveryChangeOfAnAppointment() {
        clock.moveTo(Instant.parse("2027-01-12T08:00:00Z"));
        owner = shops.signIn(owner.email(), owner.password());
        mechanic = shops.signIn(mechanic.email(), mechanic.password());
        Map<String, Object> visit = visit("2027-01-12", "14:00", "15:00");
        List<UUID> booked = new ArrayList<>();

        assertNewCopyAfter(() -> booked.add(book(visit)));
        UUID first = booked.getFirst();
        assertNewCopyAfter(() -> change(first, 0, with(visit, "mechanicId", mechanic.userId())));
        assertNewCopyAfter(() -> change(first, 1, with(visit, "status", "CANCELLED")));
        assertNewCopyAfter(() -> change(first, 2, with(visit, "mechanicId", mechanic.userId())));
        // The appointment stays, and has no mechanic any more.
        assertNewCopyAfter(
                () -> api.delete("/users/" + mechanic.userId()).as(owner).send().expect(204));
        assertNewCopyAfter(() -> change(first, 4, with(visit, "day", "2027-01-16")));
        // It is in no copy now, and neither is what happens to it.
        String without = tag();
        change(first, 5, with(with(visit, "day", "2027-01-16"), "notes", "Vine mai târziu"));
        assertThat(tag()).isEqualTo(without);
    }

    @Test
    void hasTwoHundredAppointmentsAtMostAndSaysSo() {
        clock.moveTo(Instant.parse("2027-01-12T08:00:00Z"));
        owner = shops.signIn(owner.email(), owner.password());
        jdbc.sql("""
                        INSERT INTO appointments (id, shop_id, kind, status, contact_name, starts_at, ends_at, version,
                                                  created_at, updated_at)
                        SELECT gen_random_uuid(), ?, 'VISIT', 'CONFIRMED', 'Ion Popescu', start, start + interval '1 hour', 0,
                               now(), now()
                          FROM generate_series(1, 200) AS n
                               CROSS JOIN LATERAL (SELECT timestamptz '2027-01-12 08:00Z' + n * interval '1 minute' AS start) AS t""").param(owner.shopId()).update();
        assertThat(copy().get("complete").booleanValue()).isTrue();

        UUID last = book("2027-01-13", "10:00", "11:00");

        assertThat(copy().get("complete").booleanValue()).isFalse();
        assertThat(idsIn(copy(), "appointments")).hasSize(200).doesNotContain(last);
    }

    private static Map<String, Object> visit(String day, String start, String end) {
        return Map.of(
                "day", day, "startTime", start, "endTime", end, "status", "CONFIRMED", "contactName", "Ion Popescu");
    }

    private UUID book(String day, String start, String end) {
        return book(visit(day, start, end));
    }

    private UUID book(Map<String, Object> visit) {
        return api.post("/appointments")
                .as(owner)
                .json(visit)
                .send()
                .expect(201)
                .id();
    }

    private void change(UUID visit, int version, Map<String, Object> changed) {
        api.put("/appointments/" + visit)
                .as(owner)
                .json(with(changed, "version", version))
                .send()
                .expect(200);
    }

    @Test
    void hasTheVehicleThatWasChangedLastFirst() {
        UUID second = shops.addVehicle(owner);
        api.put("/vehicles/" + car)
                .as(owner)
                .json(with(vehicleChange(0), "mileageKm", 900_000))
                .send()
                .expect(200);

        assertThat(idsIn(copy(), "vehicles")).containsExactly(car, second);
    }

    @Test
    void sendsNothingToAPhoneThatHasTheSameCopy() {
        ApiResponse first = ask(mechanic).send().expect(200);
        String tag = first.header("ETag");

        // The second is what nginx makes of it when it compresses the answer.
        for (String known : List.of(tag, "W/" + tag, "\"other\", " + tag)) {
            ApiResponse again = ask(mechanic).header("If-None-Match", known).send();
            // Without expect(): Spring leaves the headers about caching out of a 304. The copy itself was never cached.
            assertThat(again.status()).isEqualTo(304);
            assertThat(again.content()).isEmpty();
            assertThat(again.header("ETag")).isEqualTo(tag);
        }
        ask(mechanic).header("If-None-Match", "\"other\"").send().expect(200);
        ask(mechanic)
                .header("If-None-Match", "x".repeat(101))
                .send()
                .expectError(400, "VALIDATION_FAILED", "If-None-Match TOO_LONG");
    }

    @Test
    void noticesEveryChangeOfWhatItShows() {
        assertNewCopyAfter(() -> api.put("/customers/" + customer)
                .as(owner)
                .json(customerChange(0))
                .send()
                .expect(200));
        assertNewCopyAfter(() -> api.put("/service-records/" + work)
                .as(owner)
                .json(with(with(workChange(mechanic.userId(), 0), "status", "IN_PROGRESS"), "lines", null))
                .send()
                .expect(200));
        int version = get("/vehicles/" + car).get("version").intValue();
        assertNewCopyAfter(() -> api.put("/vehicles/" + car)
                .as(owner)
                .json(with(vehicleChange(version), "mileageKm", 900_000))
                .send()
                .expect(200));
        assertNewCopyAfter(() -> api.put("/job-templates/" + template)
                .as(owner)
                .json(templateChange(0))
                .send()
                .expect(200));
        assertNewCopyAfter(() -> api.put("/users/me")
                .as(mechanic)
                .json(Bodies.ownChange(0))
                .send()
                .expect(200));
        assertNewCopyAfter(() -> shops.addVehicle(owner));
        assertNewCopyAfter(
                () -> api.delete("/job-templates/" + template).as(owner).send().expect(204));
        assertNewCopyAfter(
                () -> api.delete("/service-records/" + work).as(owner).send().expect(204));
        assertNewCopyAfter(() -> api.delete("/vehicles/" + car).as(owner).send().expect(204));
    }

    /** This gives past work to someone else, and leaves the versions of the work alone. */
    @Test
    void noticesThatThePastOwnerWasWrong() {
        UUID right = shops.addCustomer(owner, "Dan Rus");

        assertNewCopyAfter(() -> api.put("/vehicles/" + car + "/customer")
                .as(owner)
                .json(ownerChange(right, "CORRECTION", 0))
                .send()
                .expect(200));

        assertThat(copy().get("serviceRecords")
                        .get(0)
                        .get("customer")
                        .get("name")
                        .stringValue())
                .isEqualTo("Dan Rus");
    }

    /** Today the vehicle changes with it, or the customer goes. The state of the copy does not rely on that. */
    @Test
    void noticesAnotherCustomerOnWorkWhoseVersionStaysTheSame() {
        UUID other = shops.addCustomer(owner, "Dan Rus");

        assertNewCopyAfter(() -> jdbc.sql("UPDATE service_records SET customer_id = ? WHERE id = ?")
                .params(other, work)
                .update());
    }

    /** One vehicle goes and another comes, and neither their number nor the sum of their versions is any different. */
    @Test
    void noticesThatOneVehicleHasTakenThePlaceOfAnother() {
        UUID sold = shops.addVehicle(owner);

        assertNewCopyAfter(() -> {
            api.delete("/vehicles/" + sold).as(owner).send().expect(204);
            shops.addVehicle(owner);
        });
    }

    /** Its time is older than everything that the phone has already seen. */
    @Test
    void noticesATransactionThatBeganEarlierAndEndsLater() {
        var transaction = new TransactionTemplate(new JdbcTransactionManager(dataSource));
        String whileItWasOpen = transaction.execute(status -> {
            jdbc.sql("""
                            UPDATE vehicles SET colour = 'verde', version = version + 1, updated_at = now() - interval '1 hour'
                            WHERE id = ?""").param(car).update();
            shops.addVehicle(owner);
            return tag();
        });

        assertThat(ask(owner)
                        .header("If-None-Match", whileItWasOpen)
                        .send()
                        .expect(200)
                        .text())
                .contains("verde");
    }

    @Test
    void forgetsAnErasedCustomerWithEverythingOfTheirs() {
        String before = tag();

        shops.eraseCustomer(owner, customer);

        String after =
                ask(owner).header("If-None-Match", before).send().expect(200).text();
        assertThat(after).doesNotContain("Ana Pop", customer.toString(), car.toString(), work.toString());
    }

    /** Nobody has changed anything, and the last day of the thirty is over. */
    @Test
    void letsGoOfWorkThatHasBecomeTooOld() {
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.of("Europe/Bucharest")));
        UUID done = addWork("DONE", today.minusDays(10));
        String before = tag();

        clock.advance(Duration.ofDays(21));
        owner = shops.signIn(owner.email(), owner.password());

        ApiResponse after = ask(owner).header("If-None-Match", before).send().expect(200);
        assertThat(idsIn(after.json(), "serviceRecords")).doesNotContain(done).contains(work);
    }

    @ParameterizedTest
    @ValueSource(strings = {"password", "session", "file"})
    void isNotSentAgainForWhatItDoesNotShow(String change) {
        String before = tag();

        switch (change) {
            case "password" -> {
                api.put("/users/me/password")
                        .as(mechanic)
                        .json(Bodies.passwordChange(mechanic.password(), "alta-cheie-dinamometrica"))
                        .send()
                        .expect(204);
            }
            case "session" -> shops.signIn(owner.email(), owner.password());
            default -> shops.addFile(owner, car);
        }

        assertThat(tag()).isEqualTo(before);
    }

    /** The new template is the last by name, so the lists are the same as before. */
    @Test
    void noticesThatItIsNoLongerEverything() {
        addTemplates(199);
        ApiResponse whole = ask(owner).send().expect(200);
        assertThat(whole.json().get("complete").booleanValue()).isTrue();

        api.post("/job-templates")
                .as(owner)
                .json(with(Bodies.newTemplate(), "name", "Șurub la carter"))
                .send()
                .expect(201);

        ApiResponse next =
                ask(owner).header("If-None-Match", whole.header("ETag")).send().expect(200);
        assertThat(next.json().get("complete").booleanValue()).isFalse();
        assertThat(next.text()).doesNotContain("Șurub la carter");
    }

    @Test
    void noticesThatAColleagueHasDeletedTheirAccount() {
        Session leaver = shops.addColleague(owner, "MECHANIC", "Xenia Pop");
        api.post("/service-records")
                .as(leaver)
                .json(with(newWork(car, leaver.userId()), "status", "DRAFT"))
                .send()
                .expect(201);
        String before = tag();

        api.post("/users/me/deletion")
                .as(leaver)
                .json(Bodies.accountDeletion(leaver.password()))
                .send()
                .expect(204);

        assertThat(ask(owner).header("If-None-Match", before).send().expect(200).text())
                .contains("Cont șters")
                .doesNotContain("Xenia");
    }

    @Test
    void saysWhenItIsNotEverything() {
        addTemplates(200);

        JsonNode copy = copy();

        assertThat(copy.get("complete").booleanValue()).isFalse();
        assertThat(copy.get("jobTemplates")).hasSize(200);
    }

    private void addTemplates(int howMany) {
        jdbc.sql("""
                        INSERT INTO job_templates (id, shop_id, name, version, created_at, updated_at)
                        SELECT gen_random_uuid(), ?, 'Lucrare ' || to_char(n, 'FM000'), 0, now(), now()
                          FROM generate_series(1, ?) AS n""").params(owner.shopId(), howMany).update();
    }

    private void assertNewCopyAfter(Runnable change) {
        String before = tag();
        assertThat(tag()).isEqualTo(before);

        change.run();

        ask(owner).header("If-None-Match", before).send().expect(200);
    }

    private String tag() {
        return ask(owner).send().expect(200).header("ETag");
    }

    private JsonNode copy() {
        return ask(owner).send().expect(200).json();
    }

    private Call ask(Session caller) {
        return api.get("/offline-copy").as(caller);
    }

    private JsonNode get(String path) {
        return api.get(path).as(owner).send().expect(200).json();
    }

    private UUID addWork(String status, LocalDate day) {
        UUID vehicle = status.equals("IN_PROGRESS") ? car : shops.addVehicle(owner);
        return api.post("/service-records")
                .as(owner)
                .json(with(with(newWork(vehicle, owner.userId()), "status", status), "serviceDate", day.toString()))
                .send()
                .expect(201)
                .id();
    }

    private static List<UUID> idsIn(JsonNode copy, String kind) {
        return StreamSupport.stream(copy.get(kind).spliterator(), false)
                .map(row -> UUID.fromString(row.get("id").stringValue()))
                .toList();
    }
}
