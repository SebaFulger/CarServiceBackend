package com.carservice.requestkey;

import static com.carservice.support.Bodies.newCustomer;
import static com.carservice.support.Bodies.newVehicle;
import static com.carservice.support.Bodies.newWork;
import static com.carservice.support.Bodies.with;
import static com.carservice.support.Bodies.workChange;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiClient.Call;
import com.carservice.support.ApiResponse;
import com.carservice.support.FakeClamd;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Race;
import com.carservice.support.Session;
import com.carservice.support.ShopRows;
import com.carservice.support.TestFiles;
import com.carservice.support.TestShops;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/** An answer gets lost, and the phone sends the same request again (ADR 0017). */
@IntegrationTest
class RequestKeyIT {

    /** @param url of the thing it makes, without its id */
    private record Creation(String name, int atOnce, String table, String url) {

        @Override
        public String toString() {
            return name;
        }
    }

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private ShopRows rows;

    @Autowired
    private FakeClamd clamd;

    @Autowired
    private JdbcClient jdbc;

    private final UUID key = UUID.randomUUID();
    private Session owner;
    private UUID car;
    private UUID work;

    @BeforeEach
    void openAShopWithWork() {
        owner = shops.registerOwner();
        car = shops.addVehicle(owner);
        work = shops.addWork(owner, car);
    }

    private static Stream<Creation> creations() {
        return Stream.of(
                new Creation("customer", 50, "customers", "/customers/"),
                new Creation("vehicle", 50, "vehicles", "/vehicles/"),
                new Creation("work", 50, "service_records", "/service-records/"),
                new Creation("file", 8, "attachments", "/attachments/"));
    }

    @ParameterizedTest
    @MethodSource("creations")
    void makesOneThingOfManyEqualRequestsAtTheSameMoment(Creation creation) {
        long before = count(creation.table());

        List<ApiResponse> answers =
                Race.of(creation.atOnce(), () -> request(creation, owner, key).send());

        assertThat(answers)
                .extracting(answer -> answer.expect(201).id())
                .hasSize(creation.atOnce())
                .containsOnly(answers.getFirst().id());
        assertThat(count(creation.table())).isEqualTo(before + 1);
        assertThat(jdbc.sql("SELECT count(*) FROM audit_log WHERE action = 'CREATED' AND subject = ?")
                        .param(answers.getFirst().id())
                        .query(Long.class)
                        .single())
                .isOne();
    }

    @ParameterizedTest
    @MethodSource("creations")
    void answersARepeatAfterADeletionWithNotFound(Creation creation) {
        UUID made = request(creation, owner, key).send().expect(201).id();
        if (creation.name().equals("customer")) {
            shops.eraseCustomer(owner, made);
        } else {
            api.delete(creation.url() + made).as(owner).send().expect(204);
        }
        List<String> before = rows.of(owner.shopId());

        assertThat(request(creation, owner, key)
                        .send()
                        .expect(404)
                        .json()
                        .get("code")
                        .stringValue())
                .endsWith("_NOT_FOUND");

        assertThat(rows.of(owner.shopId())).isEqualTo(before);
    }

    @ParameterizedTest
    @MethodSource("creations")
    void meansNothingInAnotherShop(Creation creation) {
        UUID theirs = request(creation, owner, key).send().expect(201).id();
        List<String> before = rows.of(owner.shopId());
        Session neighbour = shops.registerOwner();
        car = shops.addVehicle(neighbour);
        work = shops.addWork(neighbour, car);

        assertThat(request(creation, neighbour, key).send().expect(201).id()).isNotEqualTo(theirs);

        assertThat(rows.of(owner.shopId())).isEqualTo(before);
    }

    @Test
    void scansARepeatedFileOnlyOnce() {
        Creation file = creations().toList().getLast();
        request(file, owner, key).send().expect(201);
        int scanned = clamd.scanned();

        request(file, owner, key).send().expect(201);

        assertThat(clamd.scanned()).isEqualTo(scanned);
    }

    /** The version in a repeat is the old one. Without a key it would be a 409, or worse, an old text over a new one. */
    @Test
    void answersARepeatWithWhatAColleagueHasMadeOfItSince() {
        Map<String, Object> change = with(workChange(owner.userId(), 0), "description", "Text de pe telefon");
        assertThat(change(work, key, change).expect(200).json().get("version").intValue())
                .isEqualTo(1);
        change(work, UUID.randomUUID(), with(workChange(owner.userId(), 1), "description", "Text de la colegă"))
                .expect(200);
        List<String> before = rows.of(owner.shopId());

        ApiResponse repeat = change(work, key, change).expect(200);

        assertThat(repeat.json().get("version").intValue()).isEqualTo(2);
        assertThat(repeat.json().get("description").stringValue()).isEqualTo("Text de la colegă");
        assertThat(rows.of(owner.shopId())).isEqualTo(before);
    }

    @Test
    void changesAJobOnceHoweverManyTimesItIsAskedAtTheSameMoment() {
        Map<String, Object> change = workChange(owner.userId(), 0);

        List<ApiResponse> answers = Race.of(20, () -> change(work, key, change));

        assertThat(answers)
                .extracting(answer -> answer.expect(200).json().get("version").intValue())
                .containsOnly(1);
    }

    /** The answer would show another job than the one in the address. */
    @Test
    void refusesAKeyThatHasChangedAnotherJob() {
        UUID other = shops.addWork(owner, car);
        change(work, key, workChange(owner.userId(), 0)).expect(200);
        List<String> before = rows.of(owner.shopId());

        change(other, key, workChange(owner.userId(), 0))
                .expectError(400, "VALIDATION_FAILED", "Idempotency-Key INVALID_VALUE");

        assertThat(rows.of(owner.shopId())).isEqualTo(before);
    }

    @Test
    void refusesAKeyThatHasDoneSomethingElse() {
        api.post("/customers")
                .as(owner)
                .header("Idempotency-Key", key.toString())
                .json(newCustomer())
                .send()
                .expect(201);
        List<String> before = rows.of(owner.shopId());

        for (Creation creation : creations().skip(1).toList()) {
            request(creation, owner, key).send().expectError(400, "VALIDATION_FAILED", "Idempotency-Key INVALID_VALUE");
        }
        change(work, key, workChange(owner.userId(), 0))
                .expectError(400, "VALIDATION_FAILED", "Idempotency-Key INVALID_VALUE");

        assertThat(rows.of(owner.shopId())).isEqualTo(before);
    }

    @Test
    void keepsAKeyFreeUntilItHasDoneItsWork() {
        Map<String, Object> taken = with(newVehicle(), "licensePlate", "CJ 99 KEY");
        UUID first =
                api.post("/vehicles").as(owner).json(taken).send().expect(201).id();
        Call again = api.post("/vehicles")
                .as(owner)
                .header("Idempotency-Key", key.toString())
                .json(taken);
        again.send().expectError(409, "LICENSE_PLATE_TAKEN", "licensePlate TAKEN");
        api.delete("/vehicles/" + first).as(owner).send().expect(204);

        assertThat(api.post("/vehicles")
                        .as(owner)
                        .header("Idempotency-Key", key.toString())
                        .json(taken)
                        .send()
                        .expect(201)
                        .id())
                .isNotEqualTo(first);
    }

    @ParameterizedTest
    @ValueSource(strings = {"1", "not-a-uuid", "00000000-0000-0000-0000-00000000000g"})
    void refusesAKeyThatIsNoId(String wrong) {
        api.post("/customers")
                .as(owner)
                .header("Idempotency-Key", wrong)
                .json(newCustomer())
                .send()
                .expectError(400, "VALIDATION_FAILED", "Idempotency-Key INVALID_FORMAT");
    }

    /** Whoever has seen a key can do no more with it than without. */
    @Test
    void doesNotLetAKeyReplaceTheRole() {
        Session reader = shops.addColleague(owner, "READ_ONLY");
        Creation customer = creations().toList().getFirst();
        request(customer, owner, key).send().expect(201);

        request(customer, reader, key).send().expectError(403, "FORBIDDEN");
    }

    private Call request(Creation creation, Session caller, UUID requestKey) {
        Call request = switch (creation.name()) {
            case "customer" -> api.post("/customers").json(newCustomer());
            case "vehicle" -> api.post("/vehicles").json(with(newVehicle(), "licensePlate", "CJ 77 KEY"));
            case "work" -> api.post("/service-records").json(newWork(car, caller.userId()));
            default ->
                api.post("/uploads/attachments?fileName=fata.jpg&vehicleId=" + car + "&serviceRecordId=" + work)
                        .file("image/jpeg", TestFiles.jpeg());
        };
        return request.as(caller).header("Idempotency-Key", requestKey.toString());
    }

    private ApiResponse change(UUID job, UUID requestKey, Map<String, Object> body) {
        return api.put("/service-records/" + job)
                .as(owner)
                .header("Idempotency-Key", requestKey.toString())
                .json(body)
                .send();
    }

    private long count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table + " WHERE shop_id = ?")
                .param(owner.shopId())
                .query(Long.class)
                .single();
    }
}
