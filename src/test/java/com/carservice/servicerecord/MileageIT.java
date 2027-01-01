package com.carservice.servicerecord;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.Bodies;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Session;
import com.carservice.support.Team;
import com.carservice.support.TestShops;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestInstance.Lifecycle;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/**
 * Does this mileage fit? The example of ADR 0014, row by row, and what surrounds it.
 *
 * <p>A history is written as steps, each with the day of the job. A mechanic adds, edits the mileage, moves to another
 * day, does both at once, or changes only the text. An owner deletes, and with a reason insists on a new job, corrects one, or sets the
 * vehicle, where "-" empties it. A step that ends in "!" has to be refused.
 */
@IntegrationTest
@TestInstance(Lifecycle.PER_CLASS)
class MileageIT {

    private static final String NEW_ODOMETER = "add 03-01 200000; insist 03-10 5; ";
    private static final String EXAMPLE = NEW_ODOMETER + "add 03-20 500; ";

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    private Session owner;
    private Session mechanic;

    @BeforeAll
    void openAShop() {
        Team team = shops.registerTeam();
        owner = team.owner();
        mechanic = team.mechanic();
    }

    /** @param vehicle its mileage at the end */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "add 03-25 600 | 600 | 1",
                "add 03-25 400! | 500 | 1",
                "insist 04-01 3; add 04-05 40 | 40 | 2",
                "add 03-05 200300 | 500 | 1",
                "add 03-05 2 | 500 | 1",
                "add 03-05 1000! | 500 | 1",
                "add 03-15 300 | 500 | 1",
                "add 03-15 600! | 500 | 1",
                "add 02-01 199000 | 500 | 1",
                "add 02-01 201000! | 500 | 1",
                "text 03-10 | 500 | 1",
                "edit 03-10 7 | 500 | 1",
                "edit 03-10 900! | 500 | 1",
                "delete 03-10; add 03-25 600 | 600 | 1",
                // Moved to another day: from before the new odometer, from after it, and the new odometer itself.
                "move 03-01 03-15! | 500 | 1",
                "move 03-20 03-05! | 500 | 1",
                "move 03-20 03-12 | 500 | 1",
                "move 03-10 03-05 | 500 | 1",
                // An owner is asked too, and can insist on an older day without changing the vehicle.
                "insist 03-05 1000 | 500 | 2"
            })
    void comparesWithTheNeighboursAfterANewOdometer(String then, int vehicle, int overrides) {
        assertHistory(EXAMPLE + then, vehicle, overrides);
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "edit 03-10 7 | 7 | 1",
                "edit 03-10 3! | 5 | 1",
                "delete 03-10; add 03-25 600 | 600 | 1",
                // Another job of the day of the new odometer. The one entered last is the newest.
                "add 03-10 200100; add 03-20 40! | 200100 | 1",
                "add 03-10 200100; add 03-05 2 | 200100 | 1",
                "add 03-10 200100; add 03-05 1000! | 200100 | 1"
            })
    void comparesWithTheVehicleWhileTheNewOdometerIsTheNewestWork(String then, int vehicle, int overrides) {
        assertHistory(NEW_ODOMETER + then, vehicle, overrides);
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "add 03-10 200000; vehicle 5; add 03-25 600 | 600 | 1",
                "add 03-10 200000; vehicle -; add 03-25 600 | 600 | 1",
                "add 03-10 1425000; edit 03-10 142500! | 1425000 | 0",
                "add 03-10 1425000; correct 03-10 142500 | 142500 | 1",
                // The other way round: the old odometer was entered first.
                "add 03-01 200000; add 03-10 200100; insist 03-10 5; add 03-20 40; add 03-05 200050 | 40 | 1",
                "add 03-01 200000; add 03-10 200100; insist 03-10 5; add 03-20 40; add 03-05 2! | 40 | 1",
                "add 03-01 200000; add 03-10 200100; insist 03-10 5; add 03-20 40; add 03-15 20 | 40 | 1",
                "add 03-01 200000; add 03-10 200100; insist 03-10 5; add 03-20 40; add 03-15 3! | 40 | 1"
            })
    void followsTheVehicleAndTheOrderOfEntry(String history, int vehicle, int overrides) {
        assertHistory(history, vehicle, overrides);
    }

    /** A mechanic must not get the vehicle down by giving its newest work another day (ADR 0014). */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "add 01-01 100; add 01-10 200; edit 01-10 150! | 200 | 0",
                // Still the newest work on its new day, between the two and next to the first.
                "add 01-01 100; add 01-10 200; shift 01-10 01-05 120! | 200 | 0",
                "add 01-01 100; add 01-10 200; shift 01-10 01-01 50! | 200 | 0",
                "add 01-10 200; shift 01-10 01-05 50! | 200 | 0",
                "add 01-01 100; add 01-10 200; shift 01-10 01-05 210 | 210 | 0",
                // The other way round: it becomes the newest, and has less than the vehicle.
                "add 01-01 100; add 01-10 200; shift 01-01 01-15 150! | 200 | 0",
                "add 01-01 100; add 01-10 200; shift 01-01 01-15 250 | 250 | 0",
                // No longer the newest. The vehicle keeps what is known.
                "add 01-05 100; add 01-10 200; shift 01-10 01-01 50 | 200 | 0"
            })
    void keepsTheMileageOfTheVehicleWhenItsNewestWorkMoves(String history, int vehicle, int overrides) {
        assertHistory(history, vehicle, overrides);
    }

    private void assertHistory(String steps, int mileage, int overrides) {
        UUID car = shops.addVehicle(owner);
        // Each history begins with a vehicle whose mileage nobody knows.
        changeVehicle(car, null).expect(200);
        int before = overridesInTheLog();
        Map<String, UUID> jobs = new HashMap<>();

        for (String step : steps.split("; ")) {
            boolean refused = step.endsWith("!");
            ApiResponse answer = carryOut(step.replace("!", ""), car, jobs);
            if (refused) {
                answer.expectError(409, "MILEAGE_CONFLICT", "mileageKm OUT_OF_ORDER");
            } else {
                assertThat(answer.status()).as(step + answer.text()).isBetween(200, 204);
            }
        }

        assertThat(vehicle(car).get("mileageKm").intValue()).isEqualTo(mileage);
        assertThat(overridesInTheLog() - before).isEqualTo(overrides);
    }

    /** @param jobs by day, the one entered last */
    private ApiResponse carryOut(String step, UUID car, Map<String, UUID> jobs) {
        String[] words = step.split(" ");
        String day = words[1];
        return switch (words[0]) {
            case "add" -> add(mechanic, car, day, Integer.parseInt(words[2]), jobs, null);
            case "insist" -> add(owner, car, day, Integer.parseInt(words[2]), jobs, "Bord înlocuit");
            case "edit" -> change(mechanic, jobs.get(day), Map.of("mileageKm", Integer.parseInt(words[2])));
            case "correct" ->
                change(
                        owner,
                        jobs.get(day),
                        Map.of("mileageKm", Integer.parseInt(words[2]), "mileageOverrideReason", "O cifră în plus"));
            case "move" -> change(mechanic, jobs.get(day), Map.of("serviceDate", "2026-" + words[2]));
            case "shift" ->
                change(
                        mechanic,
                        jobs.get(day),
                        Map.of("serviceDate", "2026-" + words[2], "mileageKm", Integer.parseInt(words[3])));
            case "text" -> change(mechanic, jobs.get(day), Map.of("description", "Ceas de bord înlocuit"));
            case "delete" ->
                api.delete("/service-records/" + jobs.get(day)).as(owner).send();
            case "vehicle" -> changeVehicle(car, day.equals("-") ? null : Integer.valueOf(day));
            default -> throw new IllegalArgumentException(step);
        };
    }

    private ApiResponse add(
            Session caller, UUID car, String day, int mileageKm, Map<String, UUID> jobs, String reason) {
        Map<String, Object> work = Bodies.newWork(car, caller.userId());
        work.putAll(Map.of("serviceDate", "2026-" + day, "mileageKm", mileageKm));
        work.put("mileageOverrideReason", reason);
        ApiResponse answer = api.post("/service-records").as(caller).json(work).send();
        if (answer.status() == 201) {
            jobs.put(day, answer.id());
        }
        return answer;
    }

    private ApiResponse change(Session caller, UUID job, Map<String, Object> changes) {
        JsonNode stored =
                api.get("/service-records/" + job).as(caller).send().expect(200).json();
        UUID whoDidIt = UUID.fromString(stored.get("mechanic").get("id").stringValue());
        Map<String, Object> body =
                Bodies.workChange(whoDidIt, stored.get("version").intValue());
        body.put("serviceDate", stored.get("serviceDate").stringValue());
        body.put("mileageKm", stored.get("mileageKm").intValue());
        body.putAll(changes);
        return api.put("/service-records/" + job).as(caller).json(body).send();
    }

    private ApiResponse changeVehicle(UUID car, Integer mileageKm) {
        Map<String, Object> body =
                Bodies.vehicleChange(vehicle(car).get("version").intValue());
        body.put("mileageKm", mileageKm);
        body.put("mileageOverrideReason", "Bord înlocuit");
        return api.put("/vehicles/" + car).as(owner).json(body).send();
    }

    private JsonNode vehicle(UUID car) {
        return api.get("/vehicles/" + car).as(owner).send().expect(200).json();
    }

    private int overridesInTheLog() {
        return api.get("/audit-log?action=MILEAGE_OVERRIDDEN&size=1")
                .as(owner)
                .send()
                .expect(200)
                .json()
                .get("totalItems")
                .intValue();
    }
}
