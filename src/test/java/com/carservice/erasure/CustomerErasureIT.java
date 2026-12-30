package com.carservice.erasure;

import static com.carservice.support.Bodies.erasure;
import static com.carservice.support.Bodies.newCustomer;
import static com.carservice.support.Bodies.newVehicle;
import static com.carservice.support.Bodies.newWork;
import static com.carservice.support.Bodies.ownerChange;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.common.time.SqlTime;
import com.carservice.storage.StorageCleaner;
import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.Bodies;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Race;
import com.carservice.support.RowQueue;
import com.carservice.support.Session;
import com.carservice.support.SharedPostgres;
import com.carservice.support.SharedStorage;
import com.carservice.support.ShopRows;
import com.carservice.support.TestClock;
import com.carservice.support.TestFiles;
import com.carservice.support.TestShops;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/** After an erasure nothing of the person is left, whatever anyone does at the same moment. */
@IntegrationTest
class CustomerErasureIT {

    /** Every form in which something of the person could still be in a backup, in small letters. */
    private static final List<String> TRACES = List.of(
            "zăpodeanu",
            "zapodeanu",
            "casandra",
            "0749 817 263",
            "strada lalelelor 871",
            "b871zca",
            "b872zca",
            "wvwzzz1kzbw871263");

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private ShopRows rows;

    @Autowired
    private RowQueue queue;

    @Autowired
    private StorageCleaner storage;

    @Autowired
    private TestClock clock;

    @Autowired
    private JdbcClient jdbc;

    private Session owner;
    private UUID customer;

    @BeforeEach
    void openAShop() {
        owner = shops.registerOwner();
        customer = shops.addCustomer(owner, "Ana Pop");
    }

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @Test
    void leavesNoTraceInABackup() {
        UUID person = api.post("/customers")
                .as(owner)
                .json(with(
                        with(
                                with(
                                        with(newCustomer(), "name", "Zăpodeanu Casandra"),
                                        "email",
                                        "casandra.zapodeanu@client.test"),
                                "phone",
                                "0749 817 263"),
                        "address",
                        "Strada Lalelelor 871"))
                .send()
                .expect(201)
                .id();
        UUID car = addCar(person, "B 871 ZCA", "WVWZZZ1KZBW871263");
        UUID deletedCar = addCar(person, "B 872 ZCA", null);
        UUID work = shops.addWork(owner, car);
        api.put("/service-records/" + work)
                .as(owner)
                .json(with(
                        with(
                                with(Bodies.workChange(owner.userId(), 0), "description", "Vorbit cu Casandra"),
                                "mileageKm",
                                90_000),
                        "mileageOverrideReason",
                        "A sunat Casandra Zăpodeanu"))
                .send()
                .expect(200);
        api.post("/uploads/attachments?fileName=casandra.jpg&vehicleId=" + car)
                .as(owner)
                .file("image/jpeg", TestFiles.jpeg())
                .send()
                .expect(201);
        shops.share(owner, car);
        api.get("/customers/" + person + "/export").as(owner).send().expect(200);
        api.delete("/vehicles/" + deletedCar).as(owner).send().expect(204);
        assertThat(SharedPostgres.dump().toLowerCase()).contains(TRACES);

        erase(person).expect(204);

        String backup = SharedPostgres.dump().toLowerCase();
        assertThat(TRACES).noneMatch(backup::contains);
        // Its owners still see that somebody was erased, and who did it.
        ApiResponse log = api.get("/audit-log?subjectId=" + person).as(owner).send();
        assertThat(log.expect(200).items("action")).containsExactly("ERASED", "EXPORTED", "CREATED");
        api.get("/customers/" + person).as(owner).send().expectError(404, "CUSTOMER_NOT_FOUND");
        erase(person).expectError(404, "CUSTOMER_NOT_FOUND");
    }

    @Test
    void saysBeforehandHowMuchWillGo() {
        UUID other = shops.addCustomer(owner, "Dan Rus");
        UUID othersCar = shops.addVehicle(owner, other);
        shops.addWork(owner, othersCar);
        shops.addFile(owner, othersCar);
        UUID sold = shops.addVehicle(owner, customer);
        shops.addWork(owner, sold);
        api.put("/vehicles/" + sold + "/customer")
                .as(owner)
                .json(ownerChange(other, "TRANSFER", 0))
                .send()
                .expect(200);
        assertThat(sizeOf(customer)).isEqualTo("{\"vehicles\":0,\"serviceRecords\":0,\"attachments\":0}");
        UUID car = shops.addVehicle(owner, customer);
        shops.addVehicle(owner, customer);
        addFileOf(shops.addWork(owner, car), car);
        shops.addWork(owner, car);
        shops.addWork(owner, car);
        shops.addFile(owner, car);
        List<Long> before = List.of(count("vehicles"), count("service_records"), count("attachments"));

        assertThat(sizeOf(customer)).isEqualTo("{\"vehicles\":2,\"serviceRecords\":3,\"attachments\":2}");
        erase(customer).expect(204);

        assertThat(List.of(count("vehicles"), count("service_records"), count("attachments")))
                .containsExactly(before.get(0) - 2, before.get(1) - 3, before.get(2) - 2);
        api.get("/customers/" + customer + "/erasure").as(owner).send().expectError(404, "CUSTOMER_NOT_FOUND");
    }

    /** It is gone from the lists, so its numbers would only confuse. It goes with the customer all the same. */
    @Test
    void doesNotCountWhatTheShopHasDeletedAlready() {
        UUID car = shops.addVehicle(owner, customer);
        shops.addWork(owner, car);
        shops.addFile(owner, car);
        api.delete("/vehicles/" + car).as(owner).send().expect(204);

        assertThat(sizeOf(customer)).isEqualTo("{\"vehicles\":0,\"serviceRecords\":0,\"attachments\":0}");
        erase(customer).expect(204);

        assertNothingLeftOf(car);
    }

    @Test
    void keepsAllOthersAndAVehicleThatWasSoldBefore() {
        UUID other = shops.addCustomer(owner, "Dan Rus");
        UUID othersCar = shops.addVehicle(owner, other);
        shops.addFile(owner, othersCar);
        shops.share(owner, othersCar);
        UUID othersWork = shops.addWork(owner, othersCar);
        UUID sold = shops.addVehicle(owner, customer);
        UUID pastWork = shops.addWork(owner, sold);
        api.put("/vehicles/" + sold + "/customer")
                .as(owner)
                .json(ownerChange(other, "TRANSFER", 0))
                .send()
                .expect(200);
        UUID owned = shops.addVehicle(owner, customer);
        // Brought in by somebody else, before the customer bought the vehicle.
        UUID boughtWithIt = shops.addWork(owner, owned);
        Session stranger = shops.registerOwner();
        shops.addVehicle(stranger, shops.addCustomer(stranger, "Ana Pop"));
        List<String> strangersRows = rows.of(stranger.shopId());

        erase(customer).expect(204);

        api.get("/vehicles/" + owned).as(owner).send().expectError(404, "VEHICLE_NOT_FOUND");
        api.get("/service-records/" + boughtWithIt).as(owner).send().expectError(404, "SERVICE_RECORD_NOT_FOUND");
        api.get("/service-records/" + othersWork).as(owner).send().expect(200);
        assertThat(api.get("/vehicles/" + sold)
                        .as(owner)
                        .send()
                        .expect(200)
                        .json()
                        .get("customer")
                        .get("name")
                        .stringValue())
                .isEqualTo("Dan Rus");
        assertThat(api.get("/service-records/" + pastWork)
                        .as(owner)
                        .send()
                        .expect(200)
                        .json()
                        .has("customer"))
                .isFalse();
        assertThat(rows.of(stranger.shopId())).isEqualTo(strangersRows);
        assertThat(count("share_links")).isOne();
        assertThat(count("attachments")).isOne();
    }

    /** What was deleted lately would otherwise wait for the rest of its 30 days. */
    @Test
    void deletesTheFilesAtOnceAlsoThoseThatWereDeletedBefore() {
        UUID car = shops.addVehicle(owner, customer);
        UUID justDeleted = shops.addFile(owner, car);
        UUID work = shops.addWork(owner, car);
        addFileOf(work, car);
        shops.addFile(owner, car);
        UUID deletedCar = shops.addVehicle(owner, customer);
        shops.addFile(owner, deletedCar);
        UUID othersCar = shops.addVehicle(owner, shops.addCustomer(owner, "Dan Rus"));
        UUID othersDeleted = shops.addFile(owner, othersCar);
        UUID soldBefore = shops.addVehicle(owner, customer);
        UUID ofTheSold = shops.addFile(owner, soldBefore);
        api.put("/vehicles/" + soldBefore + "/customer")
                .as(owner)
                .json(with(ownerChange(customer, "TRANSFER", 0), "customerId", null))
                .send()
                .expect(200);
        for (String deleted : List.of(
                "/attachments/" + justDeleted,
                "/attachments/" + othersDeleted,
                "/attachments/" + ofTheSold,
                "/service-records/" + work,
                "/vehicles/" + deletedCar)) {
            api.delete(deleted).as(owner).send().expect(204);
        }
        assertThat(SharedStorage.objectsOf(owner.shopId())).hasSize(6);

        erase(customer).expect(204);
        storage.deleteDue();

        assertThat(SharedStorage.objectsOf(owner.shopId()))
                .containsExactlyInAnyOrder(owner.shopId() + "/" + othersDeleted, owner.shopId() + "/" + ofTheSold);
        clock.advance(Duration.ofDays(30));
        storage.deleteDue();
        assertThat(SharedStorage.objectsOf(owner.shopId())).isEmpty();
    }

    /** With a stronger lock on the customer the two would wait for each other. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void leavesNothingOfAJobThatIsSavedMeanwhile(boolean workFirst) {
        UUID car = shops.addVehicle(owner, customer);
        Supplier<ApiResponse> save = () -> api.post("/service-records")
                .as(owner)
                .json(newWork(car, owner.userId()))
                .send();
        Supplier<ApiResponse> erase = () -> erase(customer);

        List<ApiResponse> answers =
                queue.at("customers", customer, workFirst ? List.of(save, erase) : List.of(erase, save));

        answers.get(workFirst ? 1 : 0).expect(204);
        assertThat(answers.get(workFirst ? 0 : 1).status()).isIn(201, 404);
        assertNothingLeftOf(car);
    }

    private enum Meanwhile {
        SAVE_WORK,
        EDIT_WORK,
        DELETE_WORK,
        EDIT_CAR,
        DELETE_CAR,
        SELL_CAR,
        BUY_CAR,
        ADD_CAR,
        ADD_FILE,
        DELETE_FILE,
        SHARE,
        EDIT_CUSTOMER,
        ERASE_AS_WELL
    }

    /**
     * In no known order, and several times, because each meets the erasure at another of its steps. Every time on a new day,
     * or the limit would answer first.
     */
    @ParameterizedTest
    @EnumSource
    void getsAlongWithEverythingElse(Meanwhile meanwhile) {
        for (int i = 0; i < 6; i++) {
            jdbc.sql("DELETE FROM erasures WHERE shop_id = ?")
                    .param(owner.shopId())
                    .update();
            UUID person = shops.addCustomer(owner, "Ana Pop");
            UUID car = shops.addVehicle(owner, person);
            UUID work = shops.addWork(owner, car);
            UUID file = addFileOf(work, car);
            UUID othersCar = shops.addVehicle(owner, customer);
            Supplier<ApiResponse> other = () -> doMeanwhile(meanwhile, person, car, work, file, othersCar);

            List<ApiResponse> answers = Race.between(() -> erase(person), other, other);

            if (meanwhile == Meanwhile.ERASE_AS_WELL) {
                assertThat(answers).extracting(ApiResponse::status).containsExactlyInAnyOrder(204, 404, 404);
            } else {
                answers.getFirst().expect(204);
                assertThat(answers.subList(1, 3))
                        .allSatisfy(answer ->
                                assertThat(answer.status()).as(answer.text()).isIn(200, 201, 204, 404, 409));
            }
            assertThat(countWhere("customers", "id", person)).isZero();
            assertThat(countWhere("vehicles", "customer_id", person)).isZero();
            assertThat(countWhere("service_records", "customer_id", person)).isZero();
            if (meanwhile != Meanwhile.SELL_CAR) {
                assertNothingLeftOf(car);
                assertThat(jdbc.sql("SELECT count(*) FROM stored_object_deletions WHERE vehicle_id = ? AND due_at > ?")
                                .params(car, SqlTime.utc(clock.instant()))
                                .query(Long.class)
                                .single())
                        .isZero();
            }
        }
    }

    private ApiResponse doMeanwhile(Meanwhile what, UUID person, UUID car, UUID work, UUID file, UUID othersCar) {
        return switch (what) {
            case SAVE_WORK ->
                api.post("/service-records")
                        .as(owner)
                        .json(newWork(car, owner.userId()))
                        .send();
            case EDIT_WORK ->
                api.put("/service-records/" + work)
                        .as(owner)
                        .json(Bodies.workChange(owner.userId(), 0))
                        .send();
            case DELETE_WORK -> api.delete("/service-records/" + work).as(owner).send();
            case EDIT_CAR ->
                api.put("/vehicles/" + car)
                        .as(owner)
                        .json(Bodies.vehicleChange(0))
                        .send();
            case DELETE_CAR -> api.delete("/vehicles/" + car).as(owner).send();
            case SELL_CAR ->
                api.put("/vehicles/" + car + "/customer")
                        .as(owner)
                        .json(ownerChange(customer, "TRANSFER", 0))
                        .send();
            case BUY_CAR ->
                api.put("/vehicles/" + othersCar + "/customer")
                        .as(owner)
                        .json(ownerChange(person, "TRANSFER", 0))
                        .send();
            case ADD_CAR ->
                api.post("/vehicles")
                        .as(owner)
                        .json(with(newVehicle(), "customerId", person))
                        .send();
            case ADD_FILE ->
                api.post("/uploads/attachments?fileName=a.jpg&vehicleId=" + car)
                        .as(owner)
                        .file("image/jpeg", TestFiles.jpeg())
                        .send();
            case DELETE_FILE -> api.delete("/attachments/" + file).as(owner).send();
            case SHARE ->
                api.post("/share-links")
                        .as(owner)
                        .json(Map.of("vehicleId", car))
                        .send();
            case EDIT_CUSTOMER ->
                api.put("/customers/" + person)
                        .as(owner)
                        .json(Bodies.customerChange(0))
                        .send();
            case ERASE_AS_WELL -> erase(person);
        };
    }

    /** It is in the storage by then, and nothing names it. */
    @Test
    void refusesAnUploadThatIsOnItsWayAndDeletesTheFileWithinTheHour() {
        UUID car = shops.addVehicle(owner, customer);

        // Erased first: it has the vehicle while the upload asks for it.
        List<ApiResponse> answers = queue.at(
                "vehicles",
                car,
                List.of(
                        () -> erase(customer),
                        () -> api.post("/uploads/attachments?fileName=a.jpg&vehicleId=" + car)
                                .as(owner)
                                .file("image/jpeg", TestFiles.jpeg())
                                .send()));

        answers.getFirst().expect(204);
        answers.getLast().expectError(404, "VEHICLE_NOT_FOUND");
        assertThat(SharedStorage.objectsOf(owner.shopId())).hasSize(1);
        clock.advance(Duration.ofHours(1).plusSeconds(1));
        storage.deleteDue();
        assertThat(SharedStorage.objectsOf(owner.shopId())).isEmpty();
    }

    /** So one large customer does not keep the shop from working. */
    @Test
    void erasesACustomerWithManyVehicles() {
        IntStream.range(0, 20).forEach(i -> shops.addWork(owner, shops.addVehicle(owner, customer)));

        erase(customer).expect(204);

        assertThat(count("vehicles")).isZero();
        assertThat(count("service_records")).isZero();
        assertThat(count("work_lines")).isZero();
    }

    private String sizeOf(UUID id) {
        return api.get("/customers/" + id + "/erasure")
                .as(owner)
                .send()
                .expect(200)
                .text();
    }

    private ApiResponse erase(UUID id) {
        return erase(owner, owner.password(), id);
    }

    private ApiResponse erase(Session caller, String password, UUID id) {
        return api.post("/customers/" + id + "/erasure")
                .as(caller)
                .json(erasure(password))
                .send();
    }

    private UUID addCar(UUID person, String plate, String vin) {
        return api.post("/vehicles")
                .as(owner)
                .json(with(with(with(newVehicle(), "customerId", person), "licensePlate", plate), "vin", vin))
                .send()
                .expect(201)
                .id();
    }

    private UUID addFileOf(UUID work, UUID car) {
        return api.post("/uploads/attachments?fileName=a.jpg&vehicleId=" + car + "&serviceRecordId=" + work)
                .as(owner)
                .file("image/jpeg", TestFiles.jpeg())
                .send()
                .expect(201)
                .id();
    }

    private void assertNothingLeftOf(UUID car) {
        assertThat(countWhere("vehicles", "id", car)).isZero();
        assertThat(countWhere("service_records", "vehicle_id", car)).isZero();
        assertThat(countWhere("attachments", "vehicle_id", car)).isZero();
        assertThat(countWhere("share_links", "vehicle_id", car)).isZero();
    }

    private long count(String table) {
        return countWhere(table, "shop_id", owner.shopId());
    }

    private long countWhere(String table, String column, UUID id) {
        return jdbc.sql("SELECT count(*) FROM " + table + " WHERE " + column + " = ?")
                .param(id)
                .query(Long.class)
                .single();
    }
}
