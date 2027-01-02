package com.carservice.servicerecord;

import static com.carservice.support.ApiClient.encoded;
import static com.carservice.support.Bodies.line;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.Bodies;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Race;
import com.carservice.support.Session;
import com.carservice.support.Team;
import com.carservice.support.TestClock;
import com.carservice.support.TestShops;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

@IntegrationTest
class ServiceRecordIT {

    private static final String CONFLICT = "mileageKm OUT_OF_ORDER";

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private TestClock clock;

    @Autowired
    private JdbcClient jdbc;

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @Test
    void recordsWorkWithTheVehicleAndTheMechanic() {
        Session mechanic = shops.registerTeam().mechanic();
        UUID vehicle = addVehicle(mechanic, "CJ 12 STF");

        ApiResponse created = create(mechanic, work(vehicle, mechanic)).expect(201);

        JsonNode record = created.json();
        assertThat(record.propertyNames())
                .containsExactlyInAnyOrder(
                        "id",
                        "vehicle",
                        "mechanic",
                        "serviceDate",
                        "mileageKm",
                        "description",
                        "status",
                        "warrantyNote",
                        "lines",
                        "jobTemplates",
                        "total",
                        "createdAt",
                        "updatedAt",
                        "version");
        assertThat(record.get("vehicle").toString())
                .isEqualTo("{\"id\":\"" + vehicle
                        + "\",\"licensePlate\":\"CJ12STF\",\"brand\":\"Dacia\",\"model\":\"Logan\"}");
        assertThat(record.get("mechanic").toString())
                .isEqualTo("{\"id\":\"" + mechanic.userId() + "\",\"fullName\":\"Ioana Rusu\"}");
        assertThat(record.get("serviceDate").stringValue()).isEqualTo("2026-01-15");
        assertThat(created.text()).contains("""
                        "lines":[{"kind":"LABOR","description":"Manoperă distribuție","quantity":4.500,"unitPrice":180.00,"lineTotal":810.00},\
                        {"kind":"PART","description":"Kit distribuție","quantity":1.000,"unitPrice":1170.50,"lineTotal":1170.50}]""");
        assertThat(created.text()).contains("\"total\":1980.50");
        assertThat(get(mechanic, created.id()).expect(200).json()).isEqualTo(record);
    }

    @Test
    void namesWhoBroughtTheVehicleIn() {
        Session owner = shops.registerOwner();
        UUID ana = shops.addCustomer(owner, "Ana Pop");
        UUID id = shops.addWork(owner, shops.addVehicle(owner, ana));

        assertThat(get(owner, id).expect(200).json().get("customer").toString())
                .isEqualTo("{\"id\":\"%s\",\"name\":\"Ana Pop\",\"phone\":\"0700 000 102\"}".formatted(ana));
        assertThat(records(owner, "?q=" + encoded("ana distributia"))).containsExactly(id.toString());
        shops.addWork(owner, shops.addVehicle(owner, shops.addCustomer(owner, "Dan Rus")));
        assertThat(records(owner, "?customerId=" + ana)).containsExactly(id.toString());
        assertThat(records(owner, "?customerId=" + UUID.randomUUID())).isEmpty();
    }

    @Test
    void keepsThePastOwnerAfterASaleAndNamesTheRightOneAfterACorrection() {
        Session owner = shops.registerOwner();
        UUID vehicle = shops.addVehicle(owner);
        UUID beforeAnyone = shops.addWork(owner, vehicle);
        assertThat(get(owner, beforeAnyone).json().has("customer")).isFalse();

        // The first customer gets the work from before, whatever the reason.
        giveTo(owner, vehicle, shops.addCustomer(owner, "Ana Pop"), "TRANSFER", 0);
        assertThat(customerOf(owner, beforeAnyone)).isEqualTo("Ana Pop");

        giveTo(owner, vehicle, shops.addCustomer(owner, "Dan Ruz"), "TRANSFER", 1);
        UUID afterTheSale = shops.addWork(owner, vehicle);
        assertThat(customerOf(owner, beforeAnyone)).isEqualTo("Ana Pop");
        assertThat(customerOf(owner, afterTheSale)).isEqualTo("Dan Ruz");

        // It was another Dan who bought it. Ana did own it.
        giveTo(owner, vehicle, shops.addCustomer(owner, "Dan Rus"), "CORRECTION", 2);
        assertThat(customerOf(owner, beforeAnyone)).isEqualTo("Ana Pop");
        assertThat(customerOf(owner, afterTheSale)).isEqualTo("Dan Rus");
        assertThat(records(owner, "?q=ruz")).isEmpty();

        api.put("/vehicles/" + vehicle + "/customer")
                .as(owner)
                .json(Map.of("mode", "CORRECTION", "version", 3))
                .send()
                .expect(200);
        assertThat(get(owner, afterTheSale).json().has("customer")).isFalse();
        assertThat(customerOf(owner, beforeAnyone)).isEqualTo("Ana Pop");
    }

    @Test
    void givesTheVehicleTheMileageOfItsNewestWork() {
        Session owner = shops.registerOwner();
        UUID vehicle = addVehicle(owner, "CJ 12 STF");
        add(owner, vehicle, owner, "2026-01-20", "Schimb ulei", 3000, "390.50");
        String older = add(owner, vehicle, owner, "2026-01-10", "Frâne", 1000, "450");
        assertThat(mileageOf(owner, vehicle)).isEqualTo(3000);

        update(owner, UUID.fromString(older), with(correction(vehicle, owner, 0), "serviceDate", "2026-01-21"))
                .expect(200);

        assertThat(mileageOf(owner, vehicle)).isEqualTo(125_001);
    }

    /** Every way to lower the mileage of a vehicle that is open to a mechanic, and what an owner has to do for it. */
    @Test
    void letsOnlyAnOwnerWithAReasonLowerTheMileageOfAVehicle() {
        Team team = shops.registerTeam();
        Session owner = team.owner();
        Session mechanic = team.mechanic();
        UUID vehicle = addVehicle(owner, "CJ 12 STF");
        String first = add(mechanic, vehicle, mechanic, "2026-01-10", "Frâne", 3000, "450");
        String second = add(mechanic, vehicle, mechanic, "2026-01-20", "Schimb ulei", 5000, "390.50");

        Map<String, Object> laterDay = work(vehicle, mechanic, "2026-01-21", 4999);
        Map<String, Object> sameDay = work(vehicle, mechanic, "2026-01-20", 4999);
        for (Map<String, Object> lower : List.of(laterDay, sameDay)) {
            create(mechanic, lower).expectError(409, "MILEAGE_CONFLICT", CONFLICT);
            create(owner, lower).expectError(409, "MILEAGE_CONFLICT", CONFLICT);
            create(mechanic, withReason(lower)).expectError(403, "FORBIDDEN");
        }
        Map<String, Object> editedDown = with(work(vehicle, mechanic, "2026-01-20", 4999), "version", 0);
        update(mechanic, UUID.fromString(second), editedDown).expectError(409, "MILEAGE_CONFLICT", CONFLICT);
        update(mechanic, UUID.fromString(second), withReason(editedDown)).expectError(403, "FORBIDDEN");
        Map<String, Object> movedAhead = with(work(vehicle, mechanic, "2026-01-22", 3000), "version", 0);
        update(mechanic, UUID.fromString(first), movedAhead).expectError(409, "MILEAGE_CONFLICT", CONFLICT);
        assertThat(mileageOf(mechanic, vehicle)).isEqualTo(5000);

        create(owner, withReason(sameDay)).expect(201);
        assertThat(mileageOf(owner, vehicle)).isEqualTo(4999);
        update(owner, UUID.fromString(first), withReason(movedAhead)).expect(200);
        assertThat(mileageOf(owner, vehicle)).isEqualTo(3000);
        assertThat(api.get("/audit-log?action=MILEAGE_OVERRIDDEN")
                        .as(owner)
                        .send()
                        .expect(200)
                        .items("reason"))
                .containsExactly("Alt kilometraj la bord", "Alt kilometraj la bord");
    }

    @Test
    void keepsTheMileageInTheOrderOfTheDays() {
        Session owner = shops.registerOwner();
        UUID vehicle = addVehicle(owner, "CJ 12 STF");
        add(owner, vehicle, owner, "2026-01-10", "Frâne", 3000, "450");
        add(owner, vehicle, owner, "2026-01-20", "Schimb ulei", 5000, "390.50");

        create(owner, work(vehicle, owner, "2026-01-15", 2999)).expectError(409, "MILEAGE_CONFLICT", CONFLICT);
        create(owner, work(vehicle, owner, "2026-01-15", 5001)).expectError(409, "MILEAGE_CONFLICT", CONFLICT);
        create(owner, work(vehicle, owner, "2026-01-05", 3001)).expectError(409, "MILEAGE_CONFLICT", CONFLICT);
        create(owner, work(vehicle, owner, "2026-01-15", 3000)).expect(201);
        UUID between = create(owner, work(vehicle, owner, "2026-01-15", 5000))
                .expect(201)
                .id();
        // The day of the first two, whose order nobody knows.
        create(owner, work(vehicle, owner, "2026-01-10", 2000)).expect(201);
        assertThat(mileageOf(owner, vehicle)).isEqualTo(5000);

        update(owner, between, with(work(vehicle, owner, "2026-01-21", 4000), "version", 0))
                .expectError(409, "MILEAGE_CONFLICT", CONFLICT);
        update(owner, between, with(work(vehicle, owner, "2026-01-21", 6000), "version", 0))
                .expect(200);
        assertThat(mileageOf(owner, vehicle)).isEqualTo(6000);
        // Compared with the others, not with what it was itself.
        update(owner, between, with(work(vehicle, owner, "2026-01-09", 1500), "version", 1))
                .expect(200);
    }

    @Test
    void letsAMechanicEditWhatAnOwnerHasInsistedOn() {
        Team team = shops.registerTeam();
        Session mechanic = team.mechanic();
        UUID vehicle = addVehicle(team.owner(), "CJ 12 STF");
        add(mechanic, vehicle, mechanic, "2026-01-10", "Frâne", 200_000, "450");
        Map<String, Object> newOdometer = work(vehicle, mechanic, "2026-01-20", 5);
        UUID id = create(team.owner(), withReason(newOdometer)).expect(201).id();
        assertThat(mileageOf(mechanic, vehicle)).isEqualTo(5);

        Map<String, Object> change = with(newOdometer, "description", "Ceas de bord înlocuit");
        update(mechanic, id, with(change, "version", 0)).expect(200);

        assertThat(mileageOf(mechanic, vehicle)).isEqualTo(5);
        update(mechanic, id, with(with(change, "mileageKm", 4), "version", 1))
                .expectError(409, "MILEAGE_CONFLICT", CONFLICT);
        update(mechanic, id, with(with(change, "serviceDate", "2026-01-09"), "version", 1))
                .expect(200);
    }

    @ParameterizedTest
    @CsvSource({"0, 0.00", "0.01, 0.01", "1e3, 1000.00", "9999999999.99, 9999999999.99"})
    void keepsAmountsExactly(String sent, String stored) {
        Session owner = shops.registerOwner();
        UUID vehicle = addVehicle(owner, "CJ 12 STF");

        ApiResponse created = api.post("/service-records")
                .as(owner)
                .body("application/json", bodyWithPrice(vehicle, owner, sent))
                .send()
                .expect(201);

        assertThat(created.text()).contains("\"total\":" + stored + ",");
        assertThat(get(owner, created.id()).text()).contains("\"total\":" + stored + ",");
    }

    @ParameterizedTest
    @CsvSource({
        "0.001, TOO_MANY_DECIMALS",
        "-0.01, OUT_OF_RANGE",
        "10000000000, OUT_OF_RANGE",
        "1e1000000000, OUT_OF_RANGE",
        "'\"12.50\"', INVALID_FORMAT"
    })
    void refusesAnAmountItWouldHaveToChange(String sent, String code) {
        Session owner = shops.registerOwner();

        api.post("/service-records")
                .as(owner)
                .body("application/json", bodyWithPrice(UUID.randomUUID(), owner, sent))
                .send()
                .expectError(400, "VALIDATION_FAILED", "lines[0].unitPrice " + code);
    }

    @ParameterizedTest
    @CsvSource({
        "0.333, 0.10, 0.03",
        "1.5, 10.01, 15.02",
        "0.5, 0.01, 0.01",
        "0.499, 0.01, 0.00",
        "0.001, 9999999999.99, 10000000.00",
        "999999.999, 9999.99, 9999989990.00"
    })
    void roundsALineHalfUp(String quantity, String unitPrice, String expected) {
        Session owner = shops.registerOwner();
        UUID vehicle = addVehicle(owner, "CJ 12 STF");

        ApiResponse created = create(owner, withLines(vehicle, owner, line("PART", "x", quantity, unitPrice)))
                .expect(201);

        assertThat(created.text()).contains("\"lineTotal\":" + expected + "}", "\"total\":" + expected + ",");
        assertThat(sumInTheDatabase(created.id())).isEqualTo(expected);
    }

    @Test
    void addsUpWhatIsRoundedAlready() {
        Session owner = shops.registerOwner();
        UUID vehicle = addVehicle(owner, "CJ 12 STF");
        Map<String, Object> halfACent = line("PART", "Șaibă", "0.5", "0.01");

        assertThat(create(owner, withLines(vehicle, owner, halfACent, halfACent, halfACent))
                        .expect(201)
                        .text())
                .contains("\"total\":0.03,");
        assertThat(create(owner, withLines(vehicle, owner)).expect(201).text())
                .contains("\"lines\":[],\"jobTemplates\":[],\"total\":0.00,");
    }

    @Test
    void takesFiftyLinesUpToTheLargestTotal() {
        Session owner = shops.registerOwner();
        UUID vehicle = addVehicle(owner, "CJ 12 STF");
        Map<String, Object> line = line("PART", "x", "1", "199999999.99");
        List<Map<String, Object>> lines = new ArrayList<>(Collections.nCopies(49, line));
        lines.add(line("PART", "x", "1", "200000000.48"));

        assertThat(create(owner, with(work(vehicle, owner), "lines", lines))
                        .expect(201)
                        .text())
                .contains("\"total\":9999999999.99,");

        lines.set(49, line("PART", "x", "1", "200000000.49"));
        create(owner, with(work(vehicle, owner), "lines", lines))
                .expectError(400, "VALIDATION_FAILED", "lines OUT_OF_RANGE");
        create(owner, withLines(vehicle, owner, line("PART", "x", "999999.999", "9999999999.99")))
                .expectError(400, "VALIDATION_FAILED", "lines OUT_OF_RANGE");
        UUID existing = shops.addWork(owner, vehicle);
        update(owner, existing, with(correction(vehicle, owner, 0), "lines", lines))
                .expectError(400, "VALIDATION_FAILED", "lines OUT_OF_RANGE");
        create(owner, with(work(vehicle, owner), "lines", Collections.nCopies(51, line("PART", "x", "1", "1"))))
                .expectError(400, "VALIDATION_FAILED", "lines TOO_LONG");
    }

    @Test
    void replacesTheLinesAsAWhole() {
        Session owner = shops.registerOwner();
        UUID vehicle = addVehicle(owner, "CJ 12 STF");
        UUID id = shops.addWork(owner, vehicle);
        Map<String, Object> change = with(work(vehicle, owner), "version", 0);

        // The same sum and the same number of lines, so only a line says that something is different.
        change.put(
                "lines",
                List.of(
                        line("PART", "Kit distribuție Dacia", "1", "1170.50"),
                        line("LABOR", "Manoperă distribuție", "4.5", "180")));
        JsonNode changed = update(owner, id, change).expect(200).json();
        assertThat(changed.get("version").intValue()).isEqualTo(1);
        assertThat(changed.get("lines").get(0).get("description").stringValue()).isEqualTo("Kit distribuție Dacia");
        assertThat(get(owner, id).json()).isEqualTo(changed);
        update(owner, id, change).expectError(409, "STALE_VERSION");

        change.remove("lines");
        change.remove("warrantyNote");
        change.put("version", 1);
        JsonNode emptied = update(owner, id, change).expect(200).json();
        assertThat(emptied.get("lines").isEmpty()).isTrue();
        assertThat(emptied.has("warrantyNote")).isFalse();
        assertThat(emptied.get("total").decimalValue()).isEqualByComparingTo("0");
    }

    @Test
    void letsAnyStatusFollowAnyOtherExceptThatOnlyAnOwnerTouchesAnInvoice() {
        Team team = shops.registerTeam();
        Session mechanic = team.mechanic();
        UUID vehicle = addVehicle(team.owner(), "CJ 12 STF");
        create(mechanic, with(work(vehicle, mechanic), "status", "INVOICED")).expectError(403, "FORBIDDEN");
        UUID id = shops.addWork(mechanic, vehicle);
        int version = 0;
        for (String status : List.of("DRAFT", "IN_PROGRESS", "DONE", "IN_PROGRESS")) {
            assertThat(update(mechanic, id, with(correction(vehicle, mechanic, version), "status", status))
                            .expect(200)
                            .json()
                            .get("status")
                            .stringValue())
                    .isEqualTo(status);
            version++;
        }

        Map<String, Object> invoiced = with(correction(vehicle, mechanic, version), "status", "INVOICED");
        update(mechanic, id, invoiced).expectError(403, "FORBIDDEN");
        update(team.owner(), id, invoiced).expect(200);

        Map<String, Object> asItIs = with(invoiced, "version", version + 1);
        update(mechanic, id, asItIs).expectError(403, "FORBIDDEN");
        update(mechanic, id, with(asItIs, "status", "DONE")).expectError(403, "FORBIDDEN");
        delete(mechanic, id).expectError(403, "FORBIDDEN");
        assertThat(get(mechanic, id).json().get("status").stringValue()).isEqualTo("INVOICED");
        update(team.owner(), id, with(asItIs, "status", "DONE")).expect(200);
    }

    @Test
    void takesTodayFromTheClockInTheShop() {
        Session signedInEarlier = shops.registerOwner();
        clock.moveTo(Instant.parse("2027-01-31T21:59:00Z"));
        Session owner = shops.signIn(signedInEarlier.email(), signedInEarlier.password());
        UUID vehicle = addVehicle(owner, "CJ 12 STF");
        Map<String, Object> firstOfFebruary = with(work(vehicle, owner), "serviceDate", "2027-02-01");

        create(owner, firstOfFebruary).expectError(400, "VALIDATION_FAILED", "serviceDate IN_FUTURE");

        // Two minutes later it is past midnight in Romania, while UTC is still on the last day of January.
        clock.moveTo(Instant.parse("2027-01-31T22:01:00Z"));
        create(owner, firstOfFebruary).expect(201);
    }

    /** A slip such as 0026 for 2026. The last two are also days that Java and PostgreSQL count differently. */
    @ParameterizedTest
    @ValueSource(strings = {"1949-12-31", "0026-01-15", "1582-10-10", "0000-01-01"})
    void refusesADayBeforeNineteenFifty(String day) {
        Session owner = shops.registerOwner();
        UUID vehicle = shops.addVehicle(owner);
        UUID work = shops.addWork(owner, vehicle);

        api.post("/service-records")
                .as(owner)
                .json(with(Bodies.newWork(vehicle, owner.userId()), "serviceDate", day))
                .send()
                .expectError(400, "VALIDATION_FAILED", "serviceDate OUT_OF_RANGE");
        api.put("/service-records/" + work)
                .as(owner)
                .json(with(Bodies.workChange(owner.userId(), 0), "serviceDate", day))
                .send()
                .expectError(400, "VALIDATION_FAILED", "serviceDate OUT_OF_RANGE");
    }

    @Test
    void acceptsTheFirstDayOfNineteenFifty() {
        Session owner = shops.registerOwner();
        UUID vehicle = shops.addVehicle(owner);
        UUID work = shops.addWork(owner, vehicle);

        ApiResponse created = api.post("/service-records")
                .as(owner)
                .json(with(Bodies.newWork(vehicle, owner.userId()), "serviceDate", "1950-01-01"))
                .send()
                .expect(201);
        ApiResponse changed = api.put("/service-records/" + work)
                .as(owner)
                .json(with(Bodies.workChange(owner.userId(), 0), "serviceDate", "1950-01-01"))
                .send()
                .expect(200);

        assertThat(created.json().get("serviceDate").stringValue()).isEqualTo("1950-01-01");
        assertThat(changed.json().get("serviceDate").stringValue()).isEqualTo("1950-01-01");
    }

    @Test
    void letsOnlyAnOwnerSayThatSomeoneElseDidTheWork() {
        Team team = shops.registerTeam();
        UUID vehicle = addVehicle(team.owner(), "CJ 12 STF");
        Session mechanic = team.mechanic();

        create(mechanic, work(vehicle, team.owner())).expectError(403, "FORBIDDEN");
        create(mechanic, with(work(vehicle, mechanic), "mechanicId", UUID.randomUUID()))
                .expectError(403, "FORBIDDEN");
        UUID typedUp =
                create(team.owner(), work(vehicle, team.readOnly())).expect(201).id();
        update(mechanic, typedUp, correction(vehicle, mechanic, 0)).expectError(403, "FORBIDDEN");
        update(mechanic, typedUp, correction(vehicle, team.readOnly(), 0)).expect(200);
        update(team.owner(), typedUp, correction(vehicle, mechanic, 1)).expect(200);
    }

    @Test
    void keepsTheNameOfAColleagueWhoHasLeft() {
        Team team = shops.registerTeam();
        Session owner = team.owner();
        UUID vehicle = addVehicle(owner, "CJ 12 STF");
        UUID id = create(owner, work(vehicle, team.mechanic())).expect(201).id();
        api.delete("/users/" + team.mechanic().userId()).as(owner).send().expect(204);

        JsonNode corrected = update(owner, id, correction(vehicle, team.mechanic(), 0))
                .expect(200)
                .json();

        assertThat(corrected.get("mechanic").get("fullName").stringValue()).isEqualTo("Ioana Rusu");
        assertThat(records(owner, "?mechanicId=" + team.mechanic().userId())).containsExactly(id.toString());
        create(owner, work(vehicle, team.mechanic())).expectError(404, "USER_NOT_FOUND");
        update(owner, id, correction(vehicle, owner, 1)).expect(200);
        update(owner, id, correction(vehicle, team.mechanic(), 2)).expectError(404, "USER_NOT_FOUND");
    }

    @Test
    void refusesAnUpdateBasedOnAnOldVersion() {
        Session owner = shops.registerOwner();
        UUID vehicle = addVehicle(owner, "CJ 12 STF");
        UUID id = create(owner, work(vehicle, owner)).expect(201).id();
        Map<String, Object> change = correction(vehicle, owner, 0);

        List<Integer> answers = Race.of(4, () -> update(owner, id, change)).stream()
                .map(ApiResponse::status)
                .toList();

        assertThat(answers).containsOnlyOnce(200).containsOnly(200, 409);
        update(owner, id, change).expectError(409, "STALE_VERSION");
    }

    @Test
    void combinesFiltersAndSearch() {
        Team team = shops.registerTeam();
        Session owner = team.owner();
        Session mechanic = team.mechanic();
        UUID octavia = addVehicle(owner, "CJ 12 STF");
        UUID logan = addVehicle(owner, "B 7 XYZ");
        String brakes = add(owner, octavia, owner, "2026-01-10", "Plăcuțe de frână față", 1000, "450");
        String oil = add(owner, octavia, mechanic, "2026-01-20", "Schimb ulei și filtre", 3000, "390.50");
        String clutch = add(owner, logan, mechanic, "2026-01-20", "Kit ambreiaj", 2000, "1980");

        assertThat(records(owner, "")).containsExactly(clutch, oil, brakes);
        assertThat(records(owner, "?vehicleId=" + octavia)).containsExactly(oil, brakes);
        assertThat(records(owner, "?status=DONE&vehicleId=" + octavia)).containsExactly(oil, brakes);
        assertThat(records(owner, "?status=INVOICED")).isEmpty();
        assertThat(records(owner, "?mechanicId=" + mechanic.userId() + "&vehicleId=" + octavia))
                .containsExactly(oil);
        assertThat(records(owner, "?from=2026-01-11&to=2026-01-20")).containsExactly(clutch, oil);
        assertThat(records(owner, "?to=2026-01-10")).containsExactly(brakes);
        assertThat(records(owner, "?q=" + encoded("placute frana"))).containsExactly(brakes);
        assertThat(records(owner, "?q=" + encoded("cj-12-stf ULEI"))).containsExactly(oil);
        assertThat(records(owner, "?q=" + encoded("b7xyz ulei"))).isEmpty();
        assertThat(records(owner, "?sort=MILEAGE_KM&direction=ASC")).containsExactly(brakes, clutch, oil);
        assertThat(records(owner, "?sort=TOTAL")).containsExactly(clutch, brakes, oil);
        assertThat(records(owner, "?size=1&page=2")).containsExactly(brakes);
        assertThat(records(owner, "?vehicleId=" + UUID.randomUUID())).isEmpty();
        assertThat(records(owner, "?mechanicId=" + UUID.randomUUID())).isEmpty();
        JsonNode page = api.get("/service-records?size=2&q=dacia")
                .as(owner)
                .send()
                .expect(200)
                .json();
        assertThat(page.get("totalItems").longValue()).isEqualTo(3);
        assertThat(page.get("totalPages").intValue()).isEqualTo(2);
    }

    @ParameterizedTest
    @CsvSource({
        "from=2026-01-11&to=2026-01-10, to OUT_OF_RANGE",
        "from=11.01.2026, from INVALID_FORMAT",
        "to=2026-02-30, to INVALID_FORMAT",
        "vehicleId=1, vehicleId INVALID_FORMAT",
        "customerId=1, customerId INVALID_FORMAT",
        "status=OPEN, status INVALID_VALUE",
        "sort=DESCRIPTION, sort INVALID_VALUE"
    })
    void refusesAWrongFilter(String query, String fieldError) {
        api.get("/service-records?" + query)
                .as(shops.registerOwner())
                .send()
                .expectError(400, "VALIDATION_FAILED", fieldError);
    }

    @Test
    void namesEveryWrongField() {
        Session owner = shops.registerOwner();

        api.post("/service-records")
                .as(owner)
                .json(Map.of("description", "x".repeat(4001), "mileageKm", 10_000_000))
                .send()
                .expectError(
                        400,
                        "VALIDATION_FAILED",
                        "description TOO_LONG",
                        "mechanicId REQUIRED",
                        "mileageKm OUT_OF_RANGE",
                        "serviceDate REQUIRED",
                        "status REQUIRED",
                        "vehicleId REQUIRED");
        create(owner, with(work(UUID.randomUUID(), owner), "serviceDate", "2026-12-21T22:30:00Z"))
                .expectError(400, "VALIDATION_FAILED", "serviceDate INVALID_FORMAT");
    }

    @Test
    void deletesTheHistoryWithTheVehicleAndKeepsTheRows() {
        Session owner = shops.registerOwner();
        UUID vehicle = addVehicle(owner, "CJ 12 STF");
        UUID other = addVehicle(owner, "B 7 XYZ");
        UUID id = create(owner, work(vehicle, owner)).expect(201).id();
        UUID kept = create(owner, work(other, owner)).expect(201).id();

        api.delete("/vehicles/" + vehicle).as(owner).send().expect(204);

        get(owner, id).expectError(404, "SERVICE_RECORD_NOT_FOUND");
        update(owner, id, correction(vehicle, owner, 0)).expectError(404, "SERVICE_RECORD_NOT_FOUND");
        create(owner, work(vehicle, owner)).expectError(404, "VEHICLE_NOT_FOUND");
        assertThat(records(owner, "")).containsExactly(kept.toString());
        assertThat(jdbc.sql("SELECT deleted_at IS NOT NULL FROM service_records WHERE id = ?")
                        .param(id)
                        .query(Boolean.class)
                        .single())
                .isTrue();
    }

    @Test
    void deletesARecordOnce() {
        Session owner = shops.registerOwner();
        UUID vehicle = addVehicle(owner, "CJ 12 STF");
        UUID id = create(owner, work(vehicle, owner)).expect(201).id();

        List<Integer> answers = Race.of(3, () -> delete(owner, id)).stream()
                .map(ApiResponse::status)
                .toList();

        assertThat(answers).containsOnlyOnce(204).containsOnly(204, 404);
        get(owner, id).expectError(404, "SERVICE_RECORD_NOT_FOUND");
    }

    @SafeVarargs
    private static Map<String, Object> withLines(UUID vehicle, Session mechanic, Map<String, Object>... lines) {
        return with(work(vehicle, mechanic), "lines", List.of(lines));
    }

    /** Of what the database has made of each line. */
    private String sumInTheDatabase(UUID work) {
        return jdbc.sql("SELECT sum(line_total)::text FROM work_lines WHERE service_record_id = ?")
                .param(work)
                .query(String.class)
                .single();
    }

    private UUID addVehicle(Session caller, String plate) {
        return api.post("/vehicles")
                .as(caller)
                .json(Map.of("licensePlate", plate, "brand", "Dacia", "model", "Logan"))
                .send()
                .expect(201)
                .id();
    }

    private void giveTo(Session caller, UUID vehicle, UUID customer, String mode, int version) {
        JsonNode given = api.put("/vehicles/" + vehicle + "/customer")
                .as(caller)
                .json(Bodies.ownerChange(customer, mode, version))
                .send()
                .expect(200)
                .json();
        assertThat(given.get("customer").get("id").stringValue()).isEqualTo(customer.toString());
        assertThat(given.get("version").intValue()).isEqualTo(version + 1);
    }

    private String customerOf(Session caller, UUID work) {
        return get(caller, work).expect(200).json().get("customer").get("name").stringValue();
    }

    private int mileageOf(Session caller, UUID vehicle) {
        return api.get("/vehicles/" + vehicle)
                .as(caller)
                .send()
                .expect(200)
                .json()
                .get("mileageKm")
                .intValue();
    }

    private String add(
            Session caller,
            UUID vehicle,
            Session mechanic,
            String serviceDate,
            String description,
            int mileageKm,
            String total) {
        return create(
                        caller,
                        Map.of(
                                "vehicleId", vehicle,
                                "mechanicId", mechanic.userId(),
                                "serviceDate", serviceDate,
                                "mileageKm", mileageKm,
                                "description", description,
                                "status", "DONE",
                                "lines", List.of(Bodies.line("LABOR", "Manoperă", "1", total))))
                .expect(201)
                .id()
                .toString();
    }

    private ApiResponse create(Session caller, Map<String, Object> work) {
        return api.post("/service-records").as(caller).json(work).send();
    }

    private ApiResponse get(Session caller, UUID id) {
        return api.get("/service-records/" + id).as(caller).send();
    }

    private ApiResponse update(Session caller, UUID id, Map<String, Object> work) {
        return api.put("/service-records/" + id).as(caller).json(work).send();
    }

    private ApiResponse delete(Session caller, UUID id) {
        return api.delete("/service-records/" + id).as(caller).send();
    }

    private List<String> records(Session caller, String query) {
        return api.get("/service-records" + query).as(caller).send().expect(200).items("id");
    }

    private static Map<String, Object> work(UUID vehicle, Session mechanic, String serviceDate, int mileageKm) {
        return with(with(work(vehicle, mechanic), "serviceDate", serviceDate), "mileageKm", mileageKm);
    }

    private static Map<String, Object> withReason(Map<String, Object> work) {
        return with(work, "mileageOverrideReason", "Alt kilometraj la bord");
    }

    private static Map<String, Object> work(UUID vehicle, Session mechanic) {
        return Bodies.newWork(vehicle, mechanic.userId());
    }

    /** Always differs from what is stored: an update that changes nothing keeps its version. */
    private static Map<String, Object> correction(UUID vehicle, Session mechanic, int version) {
        Map<String, Object> work = with(work(vehicle, mechanic), "version", version);
        work.put("mileageKm", 125_001 + version);
        return work;
    }

    private static String bodyWithPrice(UUID vehicle, Session mechanic, String price) {
        return """
                {"vehicleId":"%s","mechanicId":"%s","serviceDate":"2026-01-15","mileageKm":1,"description":"x","status":"DONE",\
                "lines":[{"kind":"PART","description":"x","quantity":1,"unitPrice":%s}]}""".formatted(vehicle, mechanic.userId(), price);
    }
}
