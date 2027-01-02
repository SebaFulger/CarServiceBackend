package com.carservice.message;

import static com.carservice.support.Bodies.newVehicle;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Session;
import com.carservice.support.TestClock;
import com.carservice.support.TestShops;
import jakarta.persistence.EntityManagerFactory;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.StreamSupport;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/** Whom to call (ADR 0027). It is Tuesday, 12 January 2027, so from 13 November to 11 February. */
@IntegrationTest
class DueVehiclesIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private TestClock clock;

    @Autowired
    private EntityManagerFactory database;

    private Session owner;
    private UUID ana;

    @BeforeEach
    void openAShopWithACustomer() {
        clock.moveTo(Instant.parse("2027-01-12T08:00:00Z"));
        owner = shops.registerOwner();
        ana = shops.addCustomer(owner, "Ana Pop");
    }

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @Test
    void showsAllThatAVehicleNeedsTheEarliestFirst() {
        Map<String, Object> papers = papers("inspectionExpiresOn", "2027-01-29");
        papers.putAll(Map.of("insuranceExpiresOn", "2026-12-20", "roadTaxExpiresOn", "2027-05-01"));
        UUID car = addCar(ana, papers);
        String plate = api.get("/vehicles/" + car)
                .as(owner)
                .send()
                .json()
                .get("licensePlate")
                .stringValue();
        UUID oil = addTemplate("Ulei și filtre", Map.of("intervalKm", 10_000, "intervalMonths", 12));
        UUID brakes = addTemplate("Frâne", Map.of("intervalMonths", 24));
        UUID belt = addTemplate("Distribuție", Map.of("intervalMonths", 60));
        done(car, oil, Map.of("doneOn", "2026-02-05", "doneKm", 121_000));
        done(car, brakes, Map.of("doneOn", "2024-12-31"));
        done(car, belt, Map.of("doneOn", "2025-01-01"));

        assertThat(list("").text()).isEqualTo("""
                {"items":[{"vehicle":{"id":"%s","licensePlate":"%s","brand":"Dacia","model":"Logan"},\
                "customer":{"id":"%s","name":"Ana Pop","phone":"0700 000 102"},"mileageKm":125000,"due":[\
                {"kind":"INSURANCE","dueOn":"2026-12-20","estimated":false},\
                {"kind":"MAINTENANCE","dueOn":"2026-12-31","estimated":false,"jobTemplate":{"id":"%s","name":"Frâne"}},\
                {"kind":"INSPECTION","dueOn":"2027-01-29","estimated":false},\
                {"kind":"MAINTENANCE","dueOn":"2027-02-05","dueKm":131000,"estimated":false,\
                "jobTemplate":{"id":"%s","name":"Ulei și filtre"}}]}],\
                "page":0,"size":20,"totalItems":1,"totalPages":1}""".formatted(car, plate, ana, brakes, oil));
    }

    /** By months it would be due in November 2027, but this vehicle has already gone past the kilometres. */
    @Test
    void saysWhenADayIsOnlyWorkedOut() {
        UUID car = addCar(ana, papers("roadTaxExpiresOn", null));
        done(
                car,
                addTemplate("Ulei și filtre", Map.of("intervalKm", 10_000, "intervalMonths", 12)),
                Map.of("doneOn", "2026-11-20", "doneKm", 112_000));

        JsonNode due = items(list("")).getFirst().get("due").get(0);

        assertThat(due.get("dueOn").stringValue()).isEqualTo("2027-01-12");
        assertThat(due.get("dueKm").intValue()).isEqualTo(122_000);
        assertThat(due.get("estimated").booleanValue()).isTrue();
    }

    @Test
    void looksThirtyDaysAheadAndSixtyBack() {
        for (String paper : List.of("inspectionExpiresOn", "insuranceExpiresOn", "roadTaxExpiresOn")) {
            addCar(ana, papers(paper, "2026-11-12"));
            UUID longOverdue = addCar(ana, papers(paper, "2026-11-13"));
            UUID justInTime = addCar(ana, papers(paper, "2027-02-11"));
            addCar(ana, papers(paper, "2027-02-12"));

            assertThat(vehicles(list(""))).as(paper).containsExactly(longOverdue, justInTime);
            for (UUID shown : List.of(longOverdue, justInTime)) {
                api.delete("/vehicles/" + shown).as(owner).send().expect(204);
            }
        }
        // 00:30 on the 13th in Bucharest, and still the 12th in UTC.
        clock.moveTo(Instant.parse("2027-01-12T22:30:00Z"));
        owner = shops.signIn(owner.email(), owner.password());
        assertThat(vehicles(list(""))).hasSize(3);
    }

    @Test
    void looksAsFarForMaintenance() {
        UUID yearly = addTemplate("Revizie", Map.of("intervalMonths", 12));
        done(addCar(ana, papers("roadTaxExpiresOn", null)), yearly, Map.of("doneOn", "2025-11-12"));
        UUID longOverdue = addCar(ana, papers("roadTaxExpiresOn", null));
        done(longOverdue, yearly, Map.of("doneOn", "2025-11-13"));
        UUID justInTime = addCar(ana, papers("roadTaxExpiresOn", null));
        done(justInTime, yearly, Map.of("doneOn", "2026-02-11"));
        done(addCar(ana, papers("roadTaxExpiresOn", null)), yearly, Map.of("doneOn", "2026-02-12"));

        assertThat(vehicles(list(""))).containsExactly(longOverdue, justInTime);
    }

    @Test
    void leavesOutVehiclesWithNobodyToCall() {
        Session stranger = shops.registerOwner();
        api.post("/vehicles")
                .as(stranger)
                .json(with(
                        papers("inspectionExpiresOn", "2027-01-20"), "customerId", shops.addCustomer(stranger, "Ion")))
                .send()
                .expect(201);
        addCar(null, papers("inspectionExpiresOn", "2027-01-20"));
        UUID archived = shops.addCustomer(owner, "Dan Rus");
        UUID ofArchived = addCar(archived, papers("inspectionExpiresOn", "2027-01-20"));
        api.post("/customers/" + archived + "/archive").as(owner).send().expect(200);
        UUID deleted = addCar(ana, papers("inspectionExpiresOn", "2027-01-20"));
        api.delete("/vehicles/" + deleted).as(owner).send().expect(204);

        assertThat(list("").text())
                .isEqualTo("{\"items\":[],\"page\":0,\"size\":20,\"totalItems\":0,\"totalPages\":0}");

        api.post("/customers/" + archived + "/restore").as(owner).send().expect(200);
        assertThat(vehicles(list(""))).containsExactly(ofArchived);
    }

    @Test
    void givesEveryVehicleOnceInOneOrder() {
        List<UUID> sameDay = IntStream.range(0, 4)
                .mapToObj(i -> addCar(ana, papers("inspectionExpiresOn", "2027-01-20")))
                .toList();
        Map<String, Object> twoPapers = papers("inspectionExpiresOn", "2027-02-01");
        twoPapers.put("insuranceExpiresOn", "2027-01-15");
        UUID first = addCar(ana, twoPapers);

        // Ids are made in ascending order.
        assertThat(vehicles(list("?size=3"))).containsExactly(first, sameDay.get(0), sameDay.get(1));
        ApiResponse rest = list("?size=3&page=1");
        assertThat(vehicles(rest)).containsExactly(sameDay.get(2), sameDay.get(3));
        assertThat(rest.json().get("totalItems").longValue()).isEqualTo(5);
        assertThat(rest.json().get("totalPages").intValue()).isEqualTo(2);
        assertThat(list("?size=100&page=10000").json().get("totalItems").longValue())
                .isEqualTo(5);
        for (String[] wrong : List.of(
                new String[] {"page=-1", "page OUT_OF_RANGE"},
                new String[] {"page=10001", "page OUT_OF_RANGE"},
                new String[] {"size=0", "size OUT_OF_RANGE"},
                new String[] {"size=101", "size OUT_OF_RANGE"})) {
            api.get("/reminders?" + wrong[0]).as(owner).send().expectError(400, "VALIDATION_FAILED", wrong[1]);
        }
    }

    @Test
    void readsManyVehiclesWithAsManyStatementsAsOne() {
        UUID yearly = addTemplate("Revizie", Map.of("intervalMonths", 12));
        for (int i = 0; i < 6; i++) {
            UUID car = addCar(shops.addCustomer(owner, "Dan Rus"), papers("inspectionExpiresOn", "2027-01-20"));
            done(car, yearly, Map.of("doneOn", "2026-01-20"));
        }

        assertThat(statementsOf(6)).isEqualTo(statementsOf(1));
    }

    private long statementsOf(int vehicles) {
        Statistics statistics = database.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        statistics.setStatisticsEnabled(true);
        try {
            assertThat(vehicles(list("?size=" + vehicles))).hasSize(vehicles);
            return statistics.getPrepareStatementCount();
        } finally {
            statistics.setStatisticsEnabled(false);
        }
    }

    /** A new vehicle that has only this paper. */
    private static Map<String, Object> papers(String paper, String day) {
        Map<String, Object> car = new HashMap<>(newVehicle());
        List.of("inspectionExpiresOn", "insuranceExpiresOn", "roadTaxExpiresOn").forEach(car::remove);
        car.put(paper, day);
        return car;
    }

    private UUID addCar(UUID customer, Map<String, Object> car) {
        return api.post("/vehicles")
                .as(owner)
                .json(with(car, "customerId", customer))
                .send()
                .expect(201)
                .id();
    }

    private UUID addTemplate(String name, Map<String, Object> interval) {
        return api.post("/job-templates")
                .as(owner)
                .json(Map.of("name", name, "description", name, "lines", List.of(), "maintenance", interval))
                .send()
                .expect(201)
                .id();
    }

    /** In another shop. */
    private void done(UUID car, UUID template, Map<String, Object> work) {
        api.put("/vehicles/" + car + "/maintenance/" + template)
                .as(owner)
                .json(work)
                .send()
                .expect(200);
    }

    private ApiResponse list(String query) {
        return api.get("/reminders" + query).as(owner).send().expect(200);
    }

    private static List<JsonNode> items(ApiResponse list) {
        return StreamSupport.stream(list.json().get("items").spliterator(), false)
                .toList();
    }

    private static List<UUID> vehicles(ApiResponse list) {
        return items(list).stream()
                .map(item -> UUID.fromString(item.get("vehicle").get("id").stringValue()))
                .toList();
    }
}
