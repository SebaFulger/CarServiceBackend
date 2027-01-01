package com.carservice.document;

import static com.carservice.support.ApiClient.encoded;
import static com.carservice.support.Bodies.newCustomer;
import static com.carservice.support.Bodies.newVehicle;
import static com.carservice.support.Bodies.newWork;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Session;
import com.carservice.support.TestShops;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

@IntegrationTest
class SearchIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    private Session owner;

    @BeforeEach
    void openAShop() {
        owner = shops.registerOwner();
    }

    @Test
    void findsACustomerTheirVehicleAndItsWork() {
        UUID ana = shops.addCustomer(owner, "Ana Țurcan");
        UUID vehicle = add("/vehicles", with(with(newVehicle(), "licensePlate", "CJ 12 STF"), "customerId", ana));
        UUID work =
                add("/service-records", with(newWork(vehicle, owner.userId()), "description", "Frâne pentru Turcan"));

        assertThat(search("turcan").text()).isEqualTo("""
                        {"customers":[{"id":"%s","name":"Ana Țurcan","phone":"0700 000 102"}],\
                        "vehicles":[{"id":"%s","licensePlate":"CJ12STF","brand":"Dacia","model":"Logan","customerName":"Ana Țurcan"}],\
                        "serviceRecords":[{"id":"%s",\
                        "vehicle":{"id":"%s","licensePlate":"CJ12STF","brand":"Dacia","model":"Logan"},\
                        "serviceDate":"2026-01-15","description":"Frâne pentru Turcan"}]}""".formatted(ana, vehicle, work, vehicle));
    }

    /** Vehicles also by their owner, work only by what was done. */
    @ParameterizedTest
    @CsvSource({
        "ANA pop,         1, 1, 0",
        "0700 000 102,    1, 1, 0",
        "+40700000102,    1, 1, 0",
        "ana.pop@client,  1, 1, 0",
        "cj 12 stf,       0, 1, 0",
        "dacia logan,     0, 1, 0",
        "logan pop,       0, 1, 0",
        "DISTRIBUTIA,     0, 0, 1",
        "distributia ana, 0, 0, 0",
        "%%,              0, 0, 0",
        "--,              0, 0, 0"
    })
    void looksWhereTheContractSays(String text, int customers, int vehicles, int work) {
        UUID ana = shops.addCustomer(owner, "Ana Pop");
        UUID vehicle = add("/vehicles", with(with(newVehicle(), "licensePlate", "CJ 12 STF"), "customerId", ana));
        shops.addWork(owner, vehicle);

        JsonNode found = search(text).json();

        assertThat(List.of(
                        found.get("customers").size(),
                        found.get("vehicles").size(),
                        found.get("serviceRecords").size()))
                .containsExactly(customers, vehicles, work);
    }

    @Test
    void showsFiveOfEachWithTheNewestWorkAndVehiclesFirst() {
        UUID vehicle = null;
        for (int i = 1; i <= 6; i++) {
            shops.addCustomer(owner, "Ulei " + (7 - i));
            vehicle = add("/vehicles", with(newVehicle(), "model", "Ulei " + i));
        }
        for (int day = 11; day <= 16; day++) {
            Map<String, Object> work = with(newWork(vehicle, owner.userId()), "description", "Ulei " + day);
            add("/service-records", with(work, "serviceDate", "2026-01-" + day));
        }

        JsonNode found = search("ulei").json();

        assertThat(valuesOf(found.get("customers"), "name"))
                .containsExactly("Ulei 1", "Ulei 2", "Ulei 3", "Ulei 4", "Ulei 5");
        assertThat(valuesOf(found.get("vehicles"), "model"))
                .containsExactly("Ulei 6", "Ulei 5", "Ulei 4", "Ulei 3", "Ulei 2");
        assertThat(valuesOf(found.get("serviceRecords"), "description"))
                .containsExactly("Ulei 16", "Ulei 15", "Ulei 14", "Ulei 13", "Ulei 12");
    }

    @Test
    void leavesOutWhatIsArchivedOrDeleted() {
        UUID archived = add("/customers", with(newCustomer(), "name", "Zefir"));
        api.post("/customers/" + archived + "/archive").as(owner).send().expect(200);
        UUID kept = add("/vehicles", with(newVehicle(), "customerId", archived));
        UUID deleted = add("/vehicles", with(newVehicle(), "model", "Zefir"));
        add("/service-records", with(newWork(deleted, owner.userId()), "description", "Zefir"));
        api.delete("/vehicles/" + deleted).as(owner).send().expect(204);

        JsonNode found = search("zefir").json();

        assertThat(found.get("customers").isEmpty()).isTrue();
        assertThat(valuesOf(found.get("vehicles"), "id")).containsExactly(kept.toString());
        assertThat(found.get("serviceRecords").isEmpty()).isTrue();
    }

    @Test
    void needsAtLeastTwoCharacters() {
        for (String missing : List.of("", "?q=", "?q=%20%20", "?q=%E2%80%8B%E2%80%8B")) {
            api.get("/search" + missing).as(owner).send().expectError(400, "VALIDATION_FAILED", "q REQUIRED");
        }
        api.get("/search?q=%20a").as(owner).send().expectError(400, "VALIDATION_FAILED", "q TOO_SHORT");
        api.get("/search?q=" + "x".repeat(101)).as(owner).send().expectError(400, "VALIDATION_FAILED", "q TOO_LONG");
        api.get("/search?q=" + "x".repeat(100)).as(owner).send().expect(200);
    }

    private ApiResponse search(String text) {
        return api.get("/search?q=" + encoded(text)).as(owner).send().expect(200);
    }

    private UUID add(String path, Map<String, Object> body) {
        return api.post(path).as(owner).json(body).send().expect(201).id();
    }

    private static List<String> valuesOf(JsonNode list, String property) {
        return StreamSupport.stream(list.spliterator(), false)
                .map(item -> item.get(property).stringValue())
                .toList();
    }
}
