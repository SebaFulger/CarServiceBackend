package com.carservice.report;

import static com.carservice.support.Bodies.line;
import static com.carservice.support.Bodies.newVehicle;
import static com.carservice.support.Bodies.newWork;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Session;
import com.carservice.support.TestClock;
import com.carservice.support.TestShops;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/** The numbers of a shop (ADR 0027), added up by hand. It is 31 March 2027, unless a test says otherwise. */
@IntegrationTest
class NumbersIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private TestClock clock;

    private Session owner;
    private UUID ana;
    private UUID car;

    @BeforeEach
    void openAShopWithACar() {
        clock.moveTo(Instant.parse("2027-03-31T09:00:00Z"));
        owner = shops.registerOwner();
        ana = shops.addCustomer(owner, "Ana Pop");
        car = addCar(ana);
    }

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @Test
    void showsAnOwnerTheDayAndTheMonth() {
        addWork(car, "2027-02-28", "INVOICED", "999999.99");
        addWork(car, "2027-03-01", "DONE", "0.10");
        addWork(car, "2027-03-31", "INVOICED", "0.20");
        addWork(car, "2027-03-15", "DONE", "1234.56");
        addWork(car, "2027-03-20", "DRAFT", "50");
        addWork(car, "2027-01-07", "IN_PROGRESS", "50");
        api.put("/vehicles/" + car)
                .as(owner)
                .json(with(with(newVehicle(), "version", 0), "inspectionExpiresOn", "2027-04-01"))
                .send()
                .expect(200);

        assertThat(today(owner).text()).isEqualTo("""
                {"day":"2027-03-31","openJobs":{"count":2,"oldestDay":"2027-01-07"},"vehiclesToCall":1,\
                "thisMonth":{"jobs":3,"total":1234.86},"lastMonth":{"jobs":1,"total":999999.99}}""");
        assertThat(today(shops.addColleague(owner, "READ_ONLY")).text())
                .isEqualTo(today(owner).text());
    }

    @Test
    void showsAMechanicOnlyTheirOwnOpenJobsAndNoAmounts() {
        Session vlad = shops.addColleague(owner, "MECHANIC");
        addWork(car, "2027-03-01", "DONE", "100");
        addWork(car, "2027-02-01", "IN_PROGRESS", "100");
        api.post("/service-records")
                .as(vlad)
                .json(with(with(newWork(car, vlad.userId()), "status", "DRAFT"), "serviceDate", "2027-03-04"))
                .send()
                .expect(201);

        assertThat(today(vlad).text()).isEqualTo("""
                {"day":"2027-03-31","openJobs":{"count":1,"oldestDay":"2027-03-04"},"vehiclesToCall":0}""");
        api.get("/reports/work?from=2027-03-01&to=2027-03-31").as(vlad).send().expectError(403, "FORBIDDEN");
    }

    @Test
    void showsANewShopZeros() {
        assertThat(today(shops.registerOwner()).text()).isEqualTo("""
                {"day":"2027-03-31","openJobs":{"count":0},"vehiclesToCall":0,\
                "thisMonth":{"jobs":0,"total":0.00},"lastMonth":{"jobs":0,"total":0.00}}""");
    }

    /** One finished job on each of the last days of February and the first of March. */
    @ParameterizedTest
    @CsvSource({
        "2027-03-31, 2, 3",
        "2027-03-29, 2, 3",
        "2027-03-28, 2, 3",
        "2027-03-27, 2, 2",
        "2027-03-02, 2, 0",
        "2027-03-01, 1, 0",
        "2027-02-28, 3, 0"
    })
    void comparesTheSameDaysOfTheMonthBefore(String day, int thisMonth, int lastMonth) {
        for (String done : List.of("2027-02-26", "2027-02-27", "2027-02-28", "2027-03-01", "2027-03-02")) {
            addWork(car, done, "DONE", "10");
        }

        clock.moveTo(Instant.parse(day + "T09:00:00Z"));

        JsonNode today = today(owner).json();
        assertThat(today.get("thisMonth").get("jobs").intValue()).isEqualTo(thisMonth);
        assertThat(today.get("lastMonth").get("jobs").intValue()).isEqualTo(lastMonth);
    }

    /** It is 00:30 on 1 February in Bucharest, and still January in UTC. */
    @Test
    void countsWorkOnItsDayAndNotWhenItWasEntered() {
        clock.moveTo(Instant.parse("2027-01-31T22:30:00Z"));
        addWork(car, "2027-01-31", "DONE", "250");
        addWork(car, "2027-02-01", "DONE", "40");

        assertThat(today(owner).text())
                .contains("\"day\":\"2027-02-01\"", "\"thisMonth\":{\"jobs\":1,\"total\":40.00}");
        assertThat(report("2027-01-01", "2027-01-31").text()).contains("\"jobs\":1,\"total\":250.00,\"months\"");
        assertThat(report("2027-02-01", "2027-02-28").text()).contains("\"jobs\":1,\"total\":40.00,\"months\"");
    }

    @Test
    void reportsTheWorkOfAPeriod() {
        UUID dan = shops.addCustomer(owner, "Dan Rus");
        UUID carOfDan = addCar(dan);
        UUID nobodys = addCar(null);
        UUID oil = addTemplate("Ulei și filtre");
        UUID brakes = addTemplate("Frâne");
        UUID gone = addTemplate("Geometrie");
        addWork(car, "2026-12-14", "DONE", "5000");
        addWork(car, "2026-12-15", "DONE", "0.10", oil);
        addWork(car, "2026-12-31", "INVOICED", "0.20", oil, brakes);
        addWork(carOfDan, "2027-02-01", "DONE", "1000.01", oil, gone);
        addWork(nobodys, "2027-02-10", "INVOICED", "2500", gone);
        addWork(car, "2027-02-11", "DONE", "5000");
        addWork(car, "2027-02-05", "DRAFT", "5000", brakes);
        addWork(car, "2027-02-05", "IN_PROGRESS", "5000", brakes);
        UUID deleted = addWork(car, "2027-02-05", "DONE", "5000", brakes);
        api.delete("/service-records/" + deleted).as(owner).send().expect(204);
        api.delete("/job-templates/" + gone).as(owner).send().expect(204);

        assertThat(report("2026-12-15", "2027-02-10").text()).isEqualTo("""
                {"from":"2026-12-15","to":"2027-02-10","jobs":4,"total":3500.31,"months":[\
                {"month":"2026-12","jobs":2,"total":0.30},\
                {"month":"2027-01","jobs":0,"total":0.00},\
                {"month":"2027-02","jobs":2,"total":3500.01}],"types":[\
                {"jobTemplate":{"id":"%s","name":"Ulei și filtre"},"jobs":3},\
                {"jobTemplate":{"id":"%s","name":"Frâne"},"jobs":1}],"jobsWithoutType":1,"customers":[\
                {"customer":{"id":"%s","name":"Dan Rus","phone":"0700 000 102"},"jobs":1,"total":1000.01},\
                {"customer":{"id":"%s","name":"Ana Pop","phone":"0700 000 102"},"jobs":2,"total":0.30}]}""".formatted(oil, brakes, dan, ana));
    }

    /** Of equal ones those that come first in a Romanian dictionary, where Ș is a letter of its own after S. */
    @Test
    void namesTheFirstTenTypesAndCustomers() {
        List<String> names = List.of(
                "Suport",
                "Știft",
                "Stop",
                "Ambreiaj",
                "Baterie",
                "Curea",
                "Discuri",
                "Eșapament",
                "Far",
                "Garnitură",
                "Lanț");
        List<UUID> templates = names.stream().map(this::addTemplate).toList();
        names.forEach(name -> addWork(addCar(shops.addCustomer(owner, name)), "2027-03-01", "DONE", "10"));
        addWork(car, "2027-03-02", "DONE", "20", templates.subList(0, 6).toArray(UUID[]::new));
        addWork(car, "2027-03-02", "DONE", "20", templates.subList(6, 11).toArray(UUID[]::new));
        addWork(car, "2027-03-03", "DONE", "1", templates.getFirst());

        JsonNode report = report("2027-03-01", "2027-03-31").json();

        List<String> first =
                List.of("Ambreiaj", "Baterie", "Curea", "Discuri", "Eșapament", "Far", "Garnitură", "Lanț", "Stop");
        assertThat(namesOf(report.get("types"), "jobTemplate"))
                .hasSize(10)
                .startsWith("Suport")
                .endsWith(first.toArray(String[]::new));
        assertThat(namesOf(report.get("customers"), "customer"))
                .hasSize(10)
                .startsWith("Ana Pop")
                .endsWith(first.toArray(String[]::new));
        assertThat(report.get("jobsWithoutType").intValue()).isEqualTo(11);
    }

    @Test
    void takesAYearAtMost() {
        JsonNode months = report("2026-01-01", "2027-01-01").json().get("months");

        assertThat(months).hasSize(13);
        assertThat(months.get(0).get("month").stringValue()).isEqualTo("2026-01");
        assertThat(months.get(12).get("month").stringValue()).isEqualTo("2027-01");
        refuses("from=2026-01-01&to=2027-01-02", "to OUT_OF_RANGE");
        refuses("from=2026-01-02&to=2026-01-01", "to OUT_OF_RANGE");
        refuses("from=2026-01-01", "to REQUIRED");
        refuses("to=2026-01-01", "from REQUIRED");
        refuses("from=2026-02-29&to=2026-03-01", "from INVALID_FORMAT");
    }

    /** With the same work in both. */
    @Test
    void addsUpOneShopOnly() {
        Session stranger = shops.registerOwner();
        for (Session shop : List.of(owner, stranger)) {
            UUID customer = shops.addCustomer(shop, "Ion Popescu");
            Map<String, Object> dueCar = with(newVehicle(), "inspectionExpiresOn", "2027-04-02");
            UUID theirCar = api.post("/vehicles")
                    .as(shop)
                    .json(with(dueCar, "customerId", customer))
                    .send()
                    .expect(201)
                    .id();
            UUID type = addTemplate(shop, "Ulei și filtre");
            addWork(shop, theirCar, "2027-03-03", "DONE", "70.70", type);
            addWork(shop, theirCar, "2027-03-04", "IN_PROGRESS", "1", type);
        }

        assertThat(today(owner).text()).isEqualTo("""
                {"day":"2027-03-31","openJobs":{"count":1,"oldestDay":"2027-03-04"},"vehiclesToCall":1,\
                "thisMonth":{"jobs":1,"total":70.70},"lastMonth":{"jobs":0,"total":0.00}}""");
        JsonNode report = report("2027-03-01", "2027-03-31").json();
        assertThat(report.get("jobs").intValue()).isEqualTo(1);
        assertThat(report.get("total").decimalValue()).isEqualByComparingTo("70.70");
        assertThat(report.get("months").get(0).get("jobs").intValue()).isEqualTo(1);
        assertThat(report.get("types"))
                .hasSize(1)
                .first()
                .matches(type -> type.get("jobs").intValue() == 1);
        assertThat(report.get("customers")).hasSize(1);
        assertThat(report.get("jobsWithoutType").intValue()).isZero();
    }

    /** What an erased customer had done goes with them, and an old report shrinks. */
    @Test
    void forgetsTheWorkOfAnErasedCustomer() {
        addWork(car, "2027-03-03", "DONE", "70");
        addWork(addCar(null), "2027-03-03", "DONE", "30");

        shops.eraseCustomer(owner, ana);

        assertThat(report("2027-03-01", "2027-03-31").text())
                .contains("\"jobs\":1,\"total\":30.00,\"months\"", "\"customers\":[]");
    }

    private void refuses(String period, String error) {
        api.get("/reports/work?" + period).as(owner).send().expectError(400, "VALIDATION_FAILED", error);
    }

    private ApiResponse today(Session caller) {
        return api.get("/today").as(caller).send().expect(200);
    }

    private ApiResponse report(String from, String to) {
        return api.get("/reports/work?from=" + from + "&to=" + to)
                .as(owner)
                .send()
                .expect(200);
    }

    private static List<String> namesOf(JsonNode rows, String of) {
        return StreamSupport.stream(rows.spliterator(), false)
                .map(row -> row.get(of).get("name").stringValue())
                .toList();
    }

    /** Without papers, so nobody has to be called about it. */
    private UUID addCar(UUID customer) {
        Map<String, Object> papers = newVehicle();
        List.of("inspectionExpiresOn", "insuranceExpiresOn", "roadTaxExpiresOn").forEach(papers::remove);
        return api.post("/vehicles")
                .as(owner)
                .json(with(papers, "customerId", customer))
                .send()
                .expect(201)
                .id();
    }

    private UUID addTemplate(String name) {
        return addTemplate(owner, name);
    }

    private UUID addTemplate(Session caller, String name) {
        return api.post("/job-templates")
                .as(caller)
                .json(Map.of("name", name, "description", name, "lines", List.of()))
                .send()
                .expect(201)
                .id();
    }

    private UUID addWork(UUID vehicle, String day, String status, String total, UUID... types) {
        return addWork(owner, vehicle, day, status, total, types);
    }

    private UUID addWork(Session caller, UUID vehicle, String day, String status, String total, UUID... types) {
        Map<String, Object> work = newWork(vehicle, caller.userId());
        work.putAll(Map.of(
                "serviceDate",
                day,
                "status",
                status,
                "lines",
                List.of(line("PART", "Piese", "1", total)),
                "jobTemplateIds",
                List.of(types)));
        return api.post("/service-records")
                .as(caller)
                .json(work)
                .send()
                .expect(201)
                .id();
    }
}
