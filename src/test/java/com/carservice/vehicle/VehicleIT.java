package com.carservice.vehicle;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Race;
import com.carservice.support.Session;
import com.carservice.support.Team;
import com.carservice.support.TestShops;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

@IntegrationTest
class VehicleIT {

    private static final Map<String, Object> OCTAVIA = Map.of(
            "licensePlate", "cj 12 stf",
            "vin", "tmbzzz-1z9e2011111",
            "brand", "Škoda",
            "model", "Octavia",
            "year", 2014,
            "customerName", "Ștefan Pătrașcu",
            "customerPhone", "0744 118 203");

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void storesOneSpellingOfPlateAndVin() {
        Session mechanic = shops.registerTeam().mechanic();

        ApiResponse created = create(mechanic, OCTAVIA).expect(201);

        JsonNode vehicle = created.json();
        assertThat(vehicle.propertyNames())
                .containsExactlyInAnyOrder(
                        "id",
                        "licensePlate",
                        "vin",
                        "brand",
                        "model",
                        "year",
                        "customerName",
                        "customerPhone",
                        "createdAt",
                        "updatedAt",
                        "version");
        assertThat(vehicle.get("licensePlate").stringValue()).isEqualTo("CJ12STF");
        assertThat(vehicle.get("vin").stringValue()).isEqualTo("TMBZZZ1Z9E2011111");
        assertThat(vehicle.get("year").intValue()).isEqualTo(2014);
        assertThat(vehicle.get("version").intValue()).isZero();
        assertThat(get(mechanic, created.id()).expect(200).json()).isEqualTo(vehicle);
    }

    @Test
    void leavesOutWhatIsNotKnown() {
        Session owner = shops.registerOwner();

        JsonNode vehicle = create(owner, Map.of("licensePlate", "B 7 XYZ", "brand", "Dacia", "model", "Logan"))
                .expect(201)
                .json();

        assertThat(vehicle.propertyNames())
                .containsExactlyInAnyOrder("id", "licensePlate", "brand", "model", "createdAt", "updatedAt", "version");
    }

    @Test
    void replacesTheDetails() {
        Session owner = shops.registerOwner();
        UUID id = create(owner, OCTAVIA).expect(201).id();

        JsonNode updated = update(
                        owner,
                        id,
                        Map.of("licensePlate", "CJ-12-STF", "brand", "Skoda", "model", "Rapid", "version", 0))
                .expect(200)
                .json();

        assertThat(updated.get("model").stringValue()).isEqualTo("Rapid");
        assertThat(updated.get("version").intValue()).isEqualTo(1);
        assertThat(updated.has("vin")).isFalse();
        assertThat(get(owner, id).expect(200).json()).isEqualTo(updated);
        update(owner, id, Map.of("licensePlate", "CJ12STF", "brand", "x", "model", "y", "version", 0))
                .expectError(409, "STALE_VERSION");
    }

    @Test
    void refusesAPlateOrVinThatIsTakenInTheShop() {
        Session owner = shops.registerOwner();
        create(owner, OCTAVIA).expect(201);

        create(owner, with(OCTAVIA, "vin", "WVWZZZ1KZAW000123"))
                .expectError(409, "LICENSE_PLATE_TAKEN", "licensePlate TAKEN");
        create(owner, with(OCTAVIA, "licensePlate", "CJ 13 STF")).expectError(409, "VIN_TAKEN", "vin TAKEN");
        create(shops.registerOwner(), OCTAVIA).expect(201);
    }

    @Test
    void storesOneVehicleWhenTheSamePlateIsAddedTwiceAtOnce() {
        Session owner = shops.registerOwner();

        List<Integer> answers = Race.of(4, () -> create(owner, OCTAVIA)).stream()
                .map(ApiResponse::status)
                .toList();

        assertThat(answers).containsOnlyOnce(201).containsOnly(201, 409);
    }

    @Test
    void freesThePlateOfADeletedVehicleAndKeepsTheRow() {
        Session owner = shops.registerOwner();
        UUID id = create(owner, OCTAVIA).expect(201).id();

        delete(owner, id).expect(204);

        get(owner, id).expectError(404, "VEHICLE_NOT_FOUND");
        delete(owner, id).expectError(404, "VEHICLE_NOT_FOUND");
        assertThat(plates(owner, "")).isEmpty();
        create(owner, OCTAVIA).expect(201);
        assertThat(jdbc.sql("SELECT deleted_at IS NOT NULL FROM vehicles WHERE id = ?")
                        .param(id)
                        .query(Boolean.class)
                        .single())
                .isTrue();
    }

    @ParameterizedTest
    @CsvSource({
        "stefan octavia, CJ12STF",
        "CJ-12-STF, CJ12STF",
        "cj 12 stf, CJ12STF",
        "PĂTRAȘCU, CJ12STF",
        "0744.118, CJ12STF",
        "z9e2, CJ12STF",
        "skoda, CJ12STF",
        "logan, B7XYZ"
    })
    void findsAVehicleByAnyOfItsWords(String text, String plate) {
        Session owner = shops.registerOwner();
        create(owner, OCTAVIA).expect(201);
        create(owner, Map.of("licensePlate", "B 7 XYZ", "brand", "Dacia", "model", "Logan"))
                .expect(201);

        assertThat(plates(owner, "?q=" + encode(text))).containsExactly(plate);
    }

    @Test
    void needsEveryWordAndTreatsWildcardsAsSeparators() {
        Session owner = shops.registerOwner();
        create(owner, OCTAVIA).expect(201);

        assertThat(plates(owner, "?q=" + encode("octavia logan"))).isEmpty();
        assertThat(plates(owner, "?q=" + encode("%"))).isEmpty();
        assertThat(plates(owner, "?q=" + encode("_"))).isEmpty();
        assertThat(plates(owner, "?q=" + encode("  "))).hasSize(1);
        assertThat(plates(owner, "?q=" + encode("octa%via"))).hasSize(1);
    }

    @Test
    void sortsNamesInRomanianAndPutsTheUnknownLast() {
        Session owner = shops.registerOwner();
        create(owner, vehicle("CJ01AAA", 2020, "Zamfir Ene")).expect(201);
        create(owner, vehicle("CJ02AAA", null, "Țurcanu Mihai")).expect(201);
        create(owner, vehicle("CJ03AAA", 1999, "Tănase Dan")).expect(201);
        create(owner, vehicle("CJ04AAA", 2010, null)).expect(201);

        assertThat(plates(owner, "")).containsExactly("CJ04AAA", "CJ03AAA", "CJ02AAA", "CJ01AAA");
        assertThat(plates(owner, "?sort=CUSTOMER_NAME&direction=ASC"))
                .containsExactly("CJ03AAA", "CJ02AAA", "CJ01AAA", "CJ04AAA");
        assertThat(plates(owner, "?sort=CUSTOMER_NAME&direction=DESC"))
                .containsExactly("CJ01AAA", "CJ02AAA", "CJ03AAA", "CJ04AAA");
        assertThat(plates(owner, "?sort=YEAR&direction=ASC"))
                .containsExactly("CJ03AAA", "CJ04AAA", "CJ01AAA", "CJ02AAA");
        assertThat(plates(owner, "?sort=YEAR&direction=DESC"))
                .containsExactly("CJ01AAA", "CJ04AAA", "CJ03AAA", "CJ02AAA");
        assertThat(plates(owner, "?sort=LICENSE_PLATE&direction=ASC&size=3&page=1"))
                .containsExactly("CJ04AAA");
        assertThat(plates(owner, "?sort=BRAND")).hasSize(4);
    }

    @Test
    void namesEveryWrongField() {
        Session owner = shops.registerOwner();

        create(
                        owner,
                        Map.of(
                                "licensePlate", "-",
                                "vin", "OOOOOOOOOOOOOOOOO",
                                "brand", " ",
                                "model", "x".repeat(61),
                                "year", 1899,
                                "customerName", "x".repeat(121),
                                "customerPhone", "acasă"))
                .expectError(
                        400,
                        "VALIDATION_FAILED",
                        "brand REQUIRED",
                        "customerName TOO_LONG",
                        "customerPhone INVALID_FORMAT",
                        "licensePlate INVALID_FORMAT",
                        "model TOO_LONG",
                        "vin INVALID_FORMAT",
                        "year OUT_OF_RANGE");
        create(owner, with(OCTAVIA, "year", 2999)).expectError(400, "VALIDATION_FAILED", "year OUT_OF_RANGE");
        create(owner, with(OCTAVIA, "year", 2014.7)).expectError(400, "VALIDATION_FAILED", "year INVALID_FORMAT");
        create(owner, with(OCTAVIA, "licensePlate", "C".repeat(21)))
                .expectError(400, "VALIDATION_FAILED", "licensePlate TOO_LONG");
        update(owner, UUID.randomUUID(), OCTAVIA).expectError(400, "VALIDATION_FAILED", "version REQUIRED");
        api.get("/vehicles?q=" + "x".repeat(101)).as(owner).send().expectError(400, "VALIDATION_FAILED", "q TOO_LONG");
    }

    @Test
    void treatsAVehicleOfAnotherShopAsMissing() {
        Session stranger = shops.registerOwner();
        UUID theirs = create(stranger, OCTAVIA).expect(201).id();
        Session owner = shops.registerOwner();

        assertThat(get(owner, theirs).expectError(404, "VEHICLE_NOT_FOUND").textWithoutRequestId())
                .isEqualTo(get(owner, UUID.randomUUID()).textWithoutRequestId());
        update(owner, theirs, with(OCTAVIA, "version", 0)).expectError(404, "VEHICLE_NOT_FOUND");
        delete(owner, theirs).expectError(404, "VEHICLE_NOT_FOUND");
        assertThat(plates(owner, "?q=octavia")).isEmpty();
        assertThat(plates(stranger, "?q=octavia")).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"MECHANIC", "READ_ONLY"})
    void leavesDeletingToOwners(String role) {
        Team team = shops.registerTeam();
        UUID id = create(team.owner(), OCTAVIA).expect(201).id();

        delete(team.withRole(role), id).expectError(403, "FORBIDDEN");
        get(team.withRole(role), id).expect(200);
    }

    @Test
    void letsAReadOnlyColleagueLookButNotTouch() {
        Team team = shops.registerTeam();
        UUID id = create(team.owner(), OCTAVIA).expect(201).id();

        assertThat(plates(team.readOnly(), "")).hasSize(1);
        create(team.readOnly(), with(OCTAVIA, "licensePlate", "CJ13STF")).expectError(403, "FORBIDDEN");
        update(team.readOnly(), id, with(OCTAVIA, "version", 0)).expectError(403, "FORBIDDEN");
    }

    private ApiResponse create(Session caller, Map<String, Object> vehicle) {
        return api.post("/vehicles").as(caller).json(vehicle).send();
    }

    private ApiResponse get(Session caller, UUID id) {
        return api.get("/vehicles/" + id).as(caller).send();
    }

    private ApiResponse update(Session caller, UUID id, Map<String, Object> vehicle) {
        return api.put("/vehicles/" + id).as(caller).json(vehicle).send();
    }

    private ApiResponse delete(Session caller, UUID id) {
        return api.delete("/vehicles/" + id).as(caller).send();
    }

    private List<String> plates(Session caller, String query) {
        return api.get("/vehicles" + query).as(caller).send().expect(200).items("licensePlate");
    }

    private static Map<String, Object> vehicle(String plate, Integer year, String customerName) {
        Map<String, Object> vehicle = new HashMap<>(Map.of("licensePlate", plate, "brand", "Dacia", "model", "Logan"));
        vehicle.put("year", year);
        vehicle.put("customerName", customerName);
        return vehicle;
    }

    private static Map<String, Object> with(Map<String, Object> vehicle, String field, Object value) {
        Map<String, Object> changed = new HashMap<>(vehicle);
        changed.put(field, value);
        return changed;
    }

    private static String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8);
    }
}
