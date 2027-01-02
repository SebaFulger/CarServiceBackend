package com.carservice.vehicle;

import static com.carservice.support.ApiClient.encoded;
import static com.carservice.support.Bodies.newVehicle;
import static com.carservice.support.Bodies.vehicleChange;
import static com.carservice.support.Bodies.vinCheck;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Race;
import com.carservice.support.Session;
import com.carservice.support.Team;
import com.carservice.support.TestShops;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
            "year", 2014);

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void storesOneSpellingOfPlateAndVin() {
        Session mechanic = shops.registerTeam().mechanic();

        ApiResponse created = create(mechanic, ofStefan(mechanic)).expect(201);

        JsonNode vehicle = created.json();
        assertThat(vehicle.propertyNames())
                .containsExactlyInAnyOrder(
                        "id",
                        "licensePlate",
                        "vin",
                        "brand",
                        "model",
                        "year",
                        "customer",
                        "createdAt",
                        "updatedAt",
                        "version");
        assertThat(vehicle.get("licensePlate").stringValue()).isEqualTo("CJ12STF");
        assertThat(vehicle.get("vin").stringValue()).isEqualTo("TMBZZZ1Z9E2011111");
        assertThat(vehicle.get("year").intValue()).isEqualTo(2014);
        assertThat(vehicle.get("version").intValue()).isZero();
        assertThat(vehicle.get("customer").propertyNames()).containsExactlyInAnyOrder("id", "name", "phone");
        assertThat(vehicle.get("customer").get("name").stringValue()).isEqualTo("Ștefan Pătrașcu");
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
    void storesEverythingThereIsToKnow() {
        Session owner = shops.registerOwner();

        JsonNode vehicle = create(owner, newVehicle()).expect(201).json();

        assertThat(vehicle.get("engine").stringValue()).isEqualTo("1.5 dCi 90 CP");
        assertThat(vehicle.get("fuel").stringValue()).isEqualTo("DIESEL");
        assertThat(vehicle.get("colour").stringValue()).isEqualTo("gri");
        assertThat(vehicle.get("mileageKm").intValue()).isEqualTo(125_000);
        assertThat(vehicle.get("notes").stringValue()).isEqualTo("Cheia de rezervă e la noi");
        assertThat(vehicle.get("inspectionExpiresOn").stringValue()).isEqualTo("2027-05-14");
        assertThat(vehicle.get("insuranceExpiresOn").stringValue()).isEqualTo("2027-01-31");
        assertThat(vehicle.get("roadTaxExpiresOn").stringValue()).isEqualTo("2027-03-01");
        create(owner, with(newVehicle(), "fuel", "STEAM")).expectError(400, "VALIDATION_FAILED", "fuel INVALID_VALUE");
        create(owner, with(newVehicle(), "roadTaxExpiresOn", "2100-12-31")).expect(201);
        create(owner, with(newVehicle(), "inspectionExpiresOn", "1950-01-01")).expect(201);
    }

    @Test
    void refusesACustomerWhoDoesNotExist() {
        create(shops.registerOwner(), with(OCTAVIA, "customerId", UUID.randomUUID()))
                .expectError(404, "CUSTOMER_NOT_FOUND");
    }

    @Test
    void saysWhatAVinTellsAndWhoHasItInTheShop() {
        Session owner = shops.registerOwner();
        UUID id = create(owner, OCTAVIA).expect(201).id();

        assertThat(checkVin(owner, "tmb zzz-1z9e2011111").expect(200).text()).isEqualTo("""
                        {"vin":"TMBZZZ1Z9E2011111","brand":"Škoda","vehicle":{"id":"%s","licensePlate":"CJ12STF",\
                        "brand":"Škoda","model":"Octavia"}}""".formatted(id));
        assertThat(checkVin(shops.registerOwner(), "TMBZZZ1Z9E2011111")
                        .expect(200)
                        .text())
                .isEqualTo("{\"vin\":\"TMBZZZ1Z9E2011111\",\"brand\":\"Škoda\"}");
        delete(owner, id).expect(204);
        assertThat(checkVin(owner, "TMBZZZ1Z9E2011111").expect(200).json().has("vehicle"))
                .isFalse();
        assertThat(checkVin(owner, "99999999999999999").expect(200).text())
                .isEqualTo("{\"vin\":\"99999999999999999\"}");
        checkVin(owner, "TMB").expectError(400, "VALIDATION_FAILED", "vin INVALID_FORMAT");
    }

    @Test
    void listsTheVehiclesOfACustomerAndCountsThem() {
        Session owner = shops.registerOwner();
        UUID ana = shops.addCustomer(owner, "Ana Pop");
        shops.addVehicle(owner, ana);
        UUID sold = shops.addVehicle(owner, ana);
        shops.addVehicle(owner, shops.addCustomer(owner, "Dan Rus"));
        shops.addVehicle(owner);

        assertThat(plates(owner, "?customerId=" + ana)).hasSize(2);
        assertThat(plates(owner, "?q=dan&customerId=" + ana)).isEmpty();
        assertThat(plates(owner, "?customerId=" + UUID.randomUUID())).isEmpty();
        assertThat(vehiclesOf(owner, ana)).isEqualTo(2);
        delete(owner, sold).expect(204);
        assertThat(vehiclesOf(owner, ana)).isEqualTo(1);
    }

    /** The page of a vehicle names its customer whatever becomes of them. */
    @Test
    void namesACustomerWhoWasRenamedAndArchived() {
        Session owner = shops.registerOwner();
        UUID ana = shops.addCustomer(owner, "Ana Pop");
        UUID vehicle = shops.addVehicle(owner, ana);
        api.put("/customers/" + ana)
                .as(owner)
                .json(Map.of("name", "Ana Popescu", "version", 0))
                .send()
                .expect(200);
        api.post("/customers/" + ana + "/archive").as(owner).send().expect(200);

        assertThat(get(owner, vehicle).json().get("customer").toString())
                .isEqualTo("{\"id\":\"%s\",\"name\":\"Ana Popescu\"}".formatted(ana));
        assertThat(plates(owner, "?q=popescu")).hasSize(1);
    }

    @Test
    void lowersAMileageOnlyForAnOwnerWithAReason() {
        Team team = shops.registerTeam();
        UUID id = shops.addVehicle(team.owner());
        Map<String, Object> lower = with(vehicleChange(0), "mileageKm", 124_999);
        Map<String, Object> withReason = with(lower, "mileageOverrideReason", "Alt kilometraj la bord");

        update(team.owner(), id, lower).expectError(409, "MILEAGE_CONFLICT", "mileageKm OUT_OF_ORDER");
        update(team.mechanic(), id, lower).expectError(409, "MILEAGE_CONFLICT", "mileageKm OUT_OF_ORDER");
        Map<String, Object> none = vehicleChange(0);
        none.remove("mileageKm");
        update(team.mechanic(), id, none).expectError(409, "MILEAGE_CONFLICT", "mileageKm OUT_OF_ORDER");
        update(team.mechanic(), id, with(none, "mileageOverrideReason", "Nu se mai citește"))
                .expectError(403, "FORBIDDEN");
        update(team.mechanic(), id, withReason).expectError(403, "FORBIDDEN");
        update(team.mechanic(), id, vehicleChange(0)).expect(200);
        JsonNode lowered = update(team.owner(), id, with(withReason, "version", 1))
                .expect(200)
                .json();

        assertThat(lowered.get("mileageKm").intValue()).isEqualTo(124_999);
        assertThat(lowered.has("mileageOverrideReason")).isFalse();
        JsonNode unknown = update(
                        team.owner(), id, with(with(none, "mileageOverrideReason", "Nu se mai citește"), "version", 2))
                .expect(200)
                .json();
        assertThat(unknown.has("mileageKm")).isFalse();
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
        "patrascu octavia, CJ12STF",
        "0744.118, CJ12STF",
        "0744 118 203, CJ12STF",
        "z9e2, CJ12STF",
        "skoda, CJ12STF",
        "logan, B7XYZ"
    })
    void findsAVehicleByAnyOfItsWords(String text, String plate) {
        Session owner = shops.registerOwner();
        create(owner, ofStefan(owner)).expect(201);
        create(owner, Map.of("licensePlate", "B 7 XYZ", "brand", "Dacia", "model", "Logan"))
                .expect(201);

        assertThat(plates(owner, "?q=" + encoded(text))).containsExactly(plate);
    }

    @Test
    void needsEveryWordAndTreatsWildcardsAsSeparators() {
        Session owner = shops.registerOwner();
        create(owner, OCTAVIA).expect(201);

        assertThat(plates(owner, "?q=" + encoded("octavia logan"))).isEmpty();
        assertThat(plates(owner, "?q=" + encoded("%"))).isEmpty();
        assertThat(plates(owner, "?q=" + encoded("_"))).isEmpty();
        assertThat(plates(owner, "?q=" + encoded("  "))).hasSize(1);
        assertThat(plates(owner, "?q=" + encoded("octa%via"))).hasSize(1);
    }

    @Test
    void sortsNamesInRomanianAndPutsTheUnknownLast() {
        Session owner = shops.registerOwner();
        create(owner, vehicle("CJ01AAA", 2020, shops.addCustomer(owner, "Zamfir Ene")))
                .expect(201);
        create(owner, vehicle("CJ02AAA", null, shops.addCustomer(owner, "Țurcanu Mihai")))
                .expect(201);
        create(owner, vehicle("CJ03AAA", 1999, shops.addCustomer(owner, "Tănase Dan")))
                .expect(201);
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
                                "mileageKm", -1,
                                "insuranceExpiresOn", "0026-01-31"))
                .expectError(
                        400,
                        "VALIDATION_FAILED",
                        "brand REQUIRED",
                        "insuranceExpiresOn OUT_OF_RANGE",
                        "licensePlate INVALID_FORMAT",
                        "mileageKm OUT_OF_RANGE",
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

    private ApiResponse create(Session caller, Map<String, Object> vehicle) {
        return api.post("/vehicles").as(caller).json(vehicle).send();
    }

    private ApiResponse checkVin(Session caller, String vin) {
        return api.post("/vehicles/vin-check").as(caller).json(vinCheck(vin)).send();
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

    private int vehiclesOf(Session caller, UUID customer) {
        return api.get("/customers/" + customer)
                .as(caller)
                .send()
                .expect(200)
                .json()
                .get("vehicleCount")
                .intValue();
    }

    private Map<String, Object> ofStefan(Session caller) {
        UUID customer = api.post("/customers")
                .as(caller)
                .json(Map.of("name", "Ștefan Pătrașcu", "phone", "+40 744 118 203"))
                .send()
                .expect(201)
                .id();
        return with(OCTAVIA, "customerId", customer);
    }

    private static Map<String, Object> vehicle(String plate, Integer year, UUID customer) {
        Map<String, Object> vehicle = new HashMap<>(Map.of("licensePlate", plate, "brand", "Dacia", "model", "Logan"));
        vehicle.put("year", year);
        vehicle.put("customerId", customer);
        return vehicle;
    }
}
