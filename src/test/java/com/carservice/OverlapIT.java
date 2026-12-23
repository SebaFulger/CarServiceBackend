package com.carservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.Bodies;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Race;
import com.carservice.support.RowQueue;
import com.carservice.support.Session;
import com.carservice.support.ShopRows;
import com.carservice.support.TestShops;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Two people working on the same thing at the same moment. Mostly in both orders, which {@link RowQueue} decides. */
@IntegrationTest
class OverlapIT {

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private RowQueue queue;

    @Autowired
    private ShopRows rows;

    @Autowired
    private JdbcClient jdbc;

    private Session owner;

    @BeforeEach
    void openAShop() {
        owner = shops.registerOwner();
    }

    @ParameterizedTest
    @ValueSource(strings = {"shops", "users", "vehicles", "service_records"})
    void savesOnlyTheFirstOfTwoEditsOfOneVersion(String table) {
        Target target = target(table);

        List<ApiResponse> answers = queue.at(table, target.id(), List.of(() -> edit(target), () -> edit(target)));

        assertThat(answers.getFirst().expect(200).json().get("version").intValue())
                .isEqualTo(1);
        answers.getLast().expectError(409, "STALE_VERSION");
    }

    @ParameterizedTest
    @CsvSource({
        "users, true",
        "users, false",
        "vehicles, true",
        "vehicles, false",
        "service_records, true",
        "service_records, false"
    })
    void keepsWhatIsDeletedDeletedWhenItIsEditedMeanwhile(String table, boolean deletionFirst) {
        Target target = target(table);
        Supplier<ApiResponse> delete = () -> delete(target).expect(204);
        Supplier<ApiResponse> edit = () -> edit(target);

        List<ApiResponse> answers =
                queue.at(table, target.id(), deletionFirst ? List.of(delete, edit) : List.of(edit, delete));

        // They overlap, so an edit that gets through late may still say that it came first.
        ApiResponse edited =
                deletionFirst ? answers.getLast() : answers.getFirst().expect(200);
        assertThat(edited.status()).as(edited.text()).isIn(200, 404, 409);
        assertGone(target);
    }

    /** The deletion of a car reaches the work that someone has open in another window. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void deletesTheWorkOfACarWhileItIsEdited(boolean deletionFirst) {
        Target work = target("service_records");
        UUID car = jdbc.sql("SELECT vehicle_id FROM service_records WHERE id = ?")
                .param(work.id())
                .query(UUID.class)
                .single();
        Supplier<ApiResponse> deleteCar =
                () -> api.delete("/vehicles/" + car).as(owner).send().expect(204);
        Supplier<ApiResponse> edit = () -> edit(work);

        List<ApiResponse> answers = queue.at(
                "service_records", work.id(), deletionFirst ? List.of(deleteCar, edit) : List.of(edit, deleteCar));

        assertThat(answers).allSatisfy(answer -> assertThat(answer.status()).isIn(200, 204, 404, 409));
        assertGone(work);
    }

    /** The work is written but not yet visible when the deletion of the car looks for the work to delete. */
    @Test
    void leavesNoWorkOnACarThatIsDeletedWhileTheWorkIsAdded() {
        UUID car = shops.addVehicle(owner);
        Supplier<ApiResponse> addWork = () -> api.post("/service-records")
                .as(owner)
                .json(Bodies.newWork(car, owner.userId()))
                .send();
        Supplier<ApiResponse> deleteCar =
                () -> api.delete("/vehicles/" + car).as(owner).send();

        // The database checks the mechanic after it has written the work, so this row stops it halfway.
        List<ApiResponse> answers = queue.at("users", owner.userId(), List.of(addWork, deleteCar));

        answers.getFirst().expect(201);
        answers.getLast().expect(204);
        assertThat(jdbc.sql("SELECT count(*) FROM service_records WHERE vehicle_id = ? AND deleted_at IS NULL")
                        .param(car)
                        .query(Long.class)
                        .single())
                .isZero();
    }

    /** Demoting is in UserIT. An owner can also be shut out, or removed. */
    @ParameterizedTest
    @CsvSource({"demote, remove", "remove, deactivate", "deactivate, remove"})
    void keepsOneOwnerWhenTwoTakeEachOtherOut(String first, String second) {
        Session other = shops.addColleague(owner, "OWNER");

        List<ApiResponse> answers = queue.at(
                "shops",
                owner.shopId(),
                List.of(() -> takeOut(first, owner, other), () -> takeOut(second, other, owner)));

        assertThat(answers.getFirst().status()).isIn(200, 204);
        answers.getLast().expectError(409, "LAST_OWNER");
        api.get("/users").as(owner).send().expect(200);
    }

    @ParameterizedTest
    @CsvSource({
        "a VIN, VIN_TAKEN,   vin TAKEN",
        "a colleague, EMAIL_TAKEN, email TAKEN",
        "a new shop's email, EMAIL_TAKEN, email TAKEN"
    })
    void givesAValueToOnlyOneOfFourAtOnce(String what, String code, String fieldError) {
        String unique = UUID.randomUUID().toString();
        String email = unique + "@shop.test";

        List<ApiResponse> answers = Race.of(4, () -> switch (what) {
            case "a VIN" ->
                api.post("/vehicles")
                        .as(owner)
                        .json(Bodies.with(Bodies.newVehicle(), "vin", "WVWZZZ1KZAW000123"))
                        .send();
            case "a colleague" ->
                api.post("/users").as(owner).json(Bodies.newColleague(email)).send();
            default ->
                api.post("/auth/register")
                        .json(Bodies.with(Bodies.registration(email), "shopName", unique))
                        .send();
        });

        assertThat(answers).filteredOn(answer -> answer.status() == 201).hasSize(1);
        assertThat(answers)
                .filteredOn(answer -> answer.status() != 201)
                .allSatisfy(answer -> answer.expectError(409, code, fieldError));
        // A refused registration takes the shop it has just written with it.
        assertThat(jdbc.sql("SELECT count(*) FROM shops WHERE name = ?")
                        .param(unique)
                        .query(Long.class)
                        .single())
                .isEqualTo(what.endsWith("email") ? 1 : 0);
    }

    @Test
    void refusesAnEditThatTakesThePlateOrTheVinOfAnotherCar() {
        Map<String, Object> first = Bodies.newVehicle();
        api.post("/vehicles").as(owner).json(first).send().expect(201);
        String second = "/vehicles/" + shops.addVehicle(owner);
        List<String> before = rows.of(owner.shopId());

        for (String field : List.of("licensePlate", "vin")) {
            api.put(second)
                    .as(owner)
                    .json(Bodies.with(Bodies.vehicleChange(0), field, first.get(field)))
                    .send()
                    .expectError(409, field.equals("vin") ? "VIN_TAKEN" : "LICENSE_PLATE_TAKEN", field + " TAKEN");
        }

        assertThat(rows.of(owner.shopId())).isEqualTo(before);
    }

    /** Something two people can have open. It is new, so its version is 0. */
    private record Target(String table, UUID id, String path, Map<String, Object> change) {}

    private Target target(String table) {
        return switch (table) {
            case "shops" -> new Target(table, owner.shopId(), "/shop", Bodies.shopChange(0));
            case "users" -> {
                UUID colleague = shops.addColleague(owner, "MECHANIC").userId();
                yield new Target(table, colleague, "/users/" + colleague, Bodies.colleagueChange(0));
            }
            case "vehicles" -> {
                UUID vehicle = shops.addVehicle(owner);
                yield new Target(table, vehicle, "/vehicles/" + vehicle, Bodies.vehicleChange(0));
            }
            case "service_records" -> {
                UUID work = shops.addWork(owner, shops.addVehicle(owner));
                yield new Target(table, work, "/service-records/" + work, Bodies.workChange(owner.userId(), 0));
            }
            default -> throw new IllegalArgumentException(table);
        };
    }

    private ApiResponse edit(Target target) {
        return api.put(target.path()).as(owner).json(target.change()).send();
    }

    private ApiResponse delete(Target target) {
        return api.delete(target.path()).as(owner).send();
    }

    private void assertGone(Target target) {
        api.get(target.path()).as(owner).send().expect(404);
        assertThat(jdbc.sql("SELECT deleted_at IS NOT NULL FROM " + target.table() + " WHERE id = ?")
                        .param(target.id())
                        .query(Boolean.class)
                        .single())
                .isTrue();
    }

    private ApiResponse takeOut(String how, Session by, Session whom) {
        String path = "/users/" + whom.userId();
        Map<String, Object> change = Bodies.with(Bodies.colleagueChange(0), "role", "OWNER");
        return switch (how) {
            case "demote" ->
                api.put(path).as(by).json(Bodies.colleagueChange(0)).send();
            case "deactivate" ->
                api.put(path).as(by).json(Bodies.with(change, "active", false)).send();
            case "remove" -> api.delete(path).as(by).send();
            default -> throw new IllegalArgumentException(how);
        };
    }
}
