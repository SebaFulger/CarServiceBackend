package com.carservice.requestkey;

import static com.carservice.support.Bodies.newAppointment;
import static com.carservice.support.Bodies.newCustomer;
import static com.carservice.support.Bodies.newTimeOff;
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
import com.carservice.support.RowQueue;
import com.carservice.support.Session;
import com.carservice.support.SharedStorage;
import com.carservice.support.ShopRows;
import com.carservice.support.TestFiles;
import com.carservice.support.TestShops;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.IntStream;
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
    private RowQueue queue;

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
                new Creation("appointment", 50, "appointments", "/appointments/"),
                new Creation("time off", 50, "appointments", "/time-off/"),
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
        switch (creation.name()) {
            case "customer" -> shops.eraseCustomer(owner, made);
            // Nobody can delete one, but it goes with its vehicle.
            case "appointment" ->
                api.delete("/vehicles/" + car).as(owner).send().expect(204);
            default -> api.delete(creation.url() + made).as(owner).send().expect(204);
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

    /** Otherwise the total in the answer could be from before the change of the colleague, and the lines from after it. */
    @Test
    void letsARepeatWaitForAChangeThatIsUnderWay() {
        change(work, key, workChange(owner.userId(), 0)).expect(200);

        List<ApiResponse> answers = queue.at(
                "vehicles",
                car,
                List.of(
                        () -> change(
                                work,
                                UUID.randomUUID(),
                                with(workChange(owner.userId(), 1), "description", "Text de la colegă")),
                        () -> change(work, key, workChange(owner.userId(), 0))));

        answers.getFirst().expect(200);
        assertThat(answers.getLast().expect(200).json().get("version").intValue())
                .isEqualTo(2);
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

    @Test
    void keepsAKeyFreeWhileAChangeIsRefused() {
        change(work, key, with(workChange(owner.userId(), 0), "description", ""))
                .expect(400);
        change(work, key, workChange(owner.userId(), 7)).expectError(409, "STALE_VERSION");
        change(UUID.randomUUID(), key, workChange(owner.userId(), 0)).expectError(404, "SERVICE_RECORD_NOT_FOUND");

        change(work, key, workChange(owner.userId(), 0)).expect(200);
    }

    /** The second one waits at the key of the first, and has to do the work itself when that goes away. */
    @Test
    void doesTheWorkInTheSecondRequestIfTheFirstIsRolledBack() {
        List<ApiResponse> answers = queue.at(
                "service_records",
                work,
                List.of(
                        () -> change(work, key, workChange(owner.userId(), 7)),
                        () -> change(work, key, workChange(owner.userId(), 0))));

        answers.getFirst().expectError(409, "STALE_VERSION");
        assertThat(answers.getLast().expect(200).json().get("version").intValue())
                .isEqualTo(1);
    }

    @Test
    void usesAKeyForOneOfTwoOperationsAtTheSameMoment() {
        List<Creation> two = creations().limit(2).toList();
        long before = count("customers") + count("vehicles");

        List<ApiResponse> answers = Race.between(IntStream.range(0, 10)
                .<Supplier<ApiResponse>>mapToObj(
                        i -> () -> request(two.get(i % 2), owner, key).send())
                .toList());

        assertThat(answers).extracting(ApiResponse::status).containsOnly(201, 400);
        assertThat(count("customers") + count("vehicles")).isEqualTo(before + 1);
    }

    /** The answer got lost, and by the time of the repeat a mechanic may not touch the job any more. It is no change. */
    @Test
    void answersARepeatOfAMechanicAfterTheOwnerHasInvoicedTheJob() {
        Session mechanic = shops.addColleague(owner, "MECHANIC");
        UUID theirs = shops.addWork(mechanic, car);
        Supplier<ApiResponse> change = () -> api.put("/service-records/" + theirs)
                .as(mechanic)
                .header("Idempotency-Key", key.toString())
                .json(workChange(mechanic.userId(), 0))
                .send();
        change.get().expect(200);
        change(theirs, UUID.randomUUID(), with(workChange(mechanic.userId(), 1), "status", "INVOICED"))
                .expect(200);

        assertThat(change.get().expect(200).json().get("status").stringValue()).isEqualTo("INVOICED");
    }

    @Test
    void answersARepeatedChangeOfADeletedJobWithNotFound() {
        change(work, key, workChange(owner.userId(), 0)).expect(200);
        api.delete("/service-records/" + work).as(owner).send().expect(204);

        change(work, key, workChange(owner.userId(), 0)).expectError(404, "SERVICE_RECORD_NOT_FOUND");
    }

    /** The photo that has taken the last place must not look refused. */
    @Test
    void answersARepeatedFileWhenTheStorageIsFullSince() {
        Creation file = creations().toList().getLast();
        UUID sent = request(file, owner, key).send().expect(201).id();
        jdbc.sql("""
                        INSERT INTO attachments (id, shop_id, vehicle_id, kind, file_name, content_type, size_bytes, uploaded_by,
                                                 created_at)
                        SELECT gen_random_uuid(), shop_id, vehicle_id, kind, file_name, content_type, 1073741824, uploaded_by,
                               created_at
                          FROM attachments, generate_series(1, 5) WHERE id = ?""").param(sent).update();
        request(file, owner, UUID.randomUUID()).send().expectError(409, "STORAGE_FULL");

        assertThat(request(file, owner, key).send().expect(201).id()).isEqualTo(sent);
    }

    @Test
    void takesAFileWhoseFirstTryWasCutOffInTheMiddle() {
        int size = TestFiles.jpeg().length;
        api.sendRaw("""
                POST /api/v1/uploads/attachments?fileName=fata.jpg&vehicleId=%s HTTP/1.1
                Host: localhost
                Authorization: Bearer %s
                Idempotency-Key: %s
                Content-Type: image/jpeg
                Content-Length: %d

                """.formatted(car, owner.accessToken(), key, size)
                + new String(TestFiles.jpeg(), 0, size / 2, StandardCharsets.ISO_8859_1));
        assertThat(count("attachments")).isZero();

        request(creations().toList().getLast(), owner, key).send().expect(201);

        assertThat(count("attachments")).isOne();
        assertThat(SharedStorage.objectsOf(owner.shopId())).hasSize(1);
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
            case "appointment" ->
                api.post("/appointments")
                        .json(with(
                                with(with(newAppointment(), "vehicleId", car), "mechanicId", caller.userId()),
                                "status",
                                "CONFIRMED"));
            case "time off" -> api.post("/time-off").json(with(newTimeOff(), "mechanicId", caller.userId()));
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
