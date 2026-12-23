package com.carservice.servicerecord;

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
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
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
                        "total",
                        "createdAt",
                        "updatedAt",
                        "version");
        assertThat(record.get("vehicle").toString())
                .isEqualTo("{\"id\":\"" + vehicle
                        + "\",\"licensePlate\":\"CJ12STF\",\"brand\":\"Dacia\",\"model\":\"Logan\"}");
        assertThat(record.get("mechanic").toString())
                .isEqualTo("{\"id\":\"" + mechanic.userId() + "\",\"fullName\":\"Vlad Câmpean\"}");
        assertThat(record.get("serviceDate").stringValue()).isEqualTo("2026-01-15");
        assertThat(created.text()).contains("\"total\":1980.50");
        assertThat(get(mechanic, created.id()).expect(200).json()).isEqualTo(record);
    }

    @ParameterizedTest
    @CsvSource({"0, 0.00", "0.01, 0.01", "1e3, 1000.00", "9999999999.99, 9999999999.99"})
    void keepsAmountsExactly(String sent, String stored) {
        Session owner = shops.registerOwner();
        UUID vehicle = addVehicle(owner, "CJ 12 STF");

        ApiResponse created = api.post("/service-records")
                .as(owner)
                .body("application/json", body(vehicle, owner, sent))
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
                .body("application/json", body(UUID.randomUUID(), owner, sent))
                .send()
                .expectError(400, "VALIDATION_FAILED", "total " + code);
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
                .json(Bodies.with(Bodies.newWork(vehicle, owner.userId()), "serviceDate", day))
                .send()
                .expectError(400, "VALIDATION_FAILED", "serviceDate OUT_OF_RANGE");
        api.put("/service-records/" + work)
                .as(owner)
                .json(Bodies.with(Bodies.workChange(owner.userId(), 0), "serviceDate", day))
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
                .json(Bodies.with(Bodies.newWork(vehicle, owner.userId()), "serviceDate", "1950-01-01"))
                .send()
                .expect(201);
        ApiResponse changed = api.put("/service-records/" + work)
                .as(owner)
                .json(Bodies.with(Bodies.workChange(owner.userId(), 0), "serviceDate", "1950-01-01"))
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

        assertThat(corrected.get("mechanic").get("fullName").stringValue()).isEqualTo("Vlad Câmpean");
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
        assertThat(records(owner, "?mechanicId=" + mechanic.userId() + "&vehicleId=" + octavia))
                .containsExactly(oil);
        assertThat(records(owner, "?from=2026-01-11&to=2026-01-20")).containsExactly(clutch, oil);
        assertThat(records(owner, "?to=2026-01-10")).containsExactly(brakes);
        assertThat(records(owner, "?q=" + encode("placute frana"))).containsExactly(brakes);
        assertThat(records(owner, "?q=" + encode("cj-12-stf ULEI"))).containsExactly(oil);
        assertThat(records(owner, "?q=" + encode("b7xyz ulei"))).isEmpty();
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
                        "total REQUIRED",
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
    void leavesNoWorkOnAVehicleThatIsDeletedMeanwhile() {
        Session owner = shops.registerOwner();
        for (int round = 0; round < 10; round++) {
            UUID vehicle = addVehicle(owner, "CJ 12 STF");

            Race.between(
                    () -> create(owner, work(vehicle, owner)),
                    () -> create(owner, work(vehicle, owner)),
                    () -> api.delete("/vehicles/" + vehicle).as(owner).send().expect(204));

            assertThat(jdbc.sql("SELECT count(*) FROM service_records WHERE vehicle_id = ? AND deleted_at IS NULL")
                            .param(vehicle)
                            .query(Long.class)
                            .single())
                    .isZero();
        }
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

    @Test
    void treatsWhatBelongsToAnotherShopAsMissing() {
        Session stranger = shops.registerOwner();
        UUID theirVehicle = addVehicle(stranger, "CJ 12 STF");
        UUID theirs = create(stranger, work(theirVehicle, stranger)).expect(201).id();
        Session owner = shops.registerOwner();
        UUID mine = addVehicle(owner, "CJ 12 STF");

        assertThat(get(owner, theirs)
                        .expectError(404, "SERVICE_RECORD_NOT_FOUND")
                        .textWithoutRequestId())
                .isEqualTo(get(owner, UUID.randomUUID()).textWithoutRequestId());
        update(owner, theirs, correction(mine, owner, 0)).expectError(404, "SERVICE_RECORD_NOT_FOUND");
        delete(owner, theirs).expectError(404, "SERVICE_RECORD_NOT_FOUND");
        create(owner, work(theirVehicle, owner)).expectError(404, "VEHICLE_NOT_FOUND");
        create(owner, work(mine, stranger)).expectError(404, "USER_NOT_FOUND");
        assertThat(records(owner, "")).isEmpty();
        assertThat(records(owner, "?vehicleId=" + theirVehicle)).isEmpty();
        get(stranger, theirs).expect(200);
    }

    @Test
    void givesEachRoleWhatItMayDo() {
        Team team = shops.registerTeam();
        UUID vehicle = addVehicle(team.owner(), "CJ 12 STF");
        UUID id = create(team.owner(), work(vehicle, team.owner())).expect(201).id();

        get(team.readOnly(), id).expect(200);
        assertThat(records(team.readOnly(), "")).hasSize(1);
        create(team.readOnly(), work(vehicle, team.readOnly())).expectError(403, "FORBIDDEN");
        update(team.readOnly(), id, correction(vehicle, team.owner(), 0)).expectError(403, "FORBIDDEN");
        delete(team.readOnly(), id).expectError(403, "FORBIDDEN");
        delete(team.mechanic(), id).expectError(403, "FORBIDDEN");
        delete(team.owner(), id).expect(204);
    }

    private UUID addVehicle(Session caller, String plate) {
        return api.post("/vehicles")
                .as(caller)
                .json(Map.of("licensePlate", plate, "brand", "Dacia", "model", "Logan"))
                .send()
                .expect(201)
                .id();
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
                                "total", new BigDecimal(total)))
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

    private static Map<String, Object> work(UUID vehicle, Session mechanic) {
        return Map.of(
                "vehicleId",
                vehicle,
                "mechanicId",
                mechanic.userId(),
                "serviceDate",
                "2026-01-15",
                "mileageKm",
                125_000,
                "description",
                "Înlocuit distribuția",
                "total",
                new BigDecimal("1980.50"));
    }

    /** Always differs from what is stored: an update that changes nothing keeps its version. */
    private static Map<String, Object> correction(UUID vehicle, Session mechanic, int version) {
        Map<String, Object> work = with(work(vehicle, mechanic), "version", version);
        work.put("mileageKm", 125_001 + version);
        return work;
    }

    private static String body(UUID vehicle, Session mechanic, String total) {
        return """
                {"vehicleId":"%s","mechanicId":"%s","serviceDate":"2026-01-15","mileageKm":1,"description":"x","total":%s}""".formatted(vehicle, mechanic.userId(), total);
    }

    private static Map<String, Object> with(Map<String, Object> work, String field, Object value) {
        Map<String, Object> changed = new HashMap<>(work);
        changed.put(field, value);
        return changed;
    }

    private static String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8);
    }
}
