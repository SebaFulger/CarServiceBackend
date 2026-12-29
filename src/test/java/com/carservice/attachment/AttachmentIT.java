package com.carservice.attachment;

import static com.carservice.support.ApiClient.encoded;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.Download;
import com.carservice.support.FakeClamd;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Race;
import com.carservice.support.RowQueue;
import com.carservice.support.Session;
import com.carservice.support.SharedStorage;
import com.carservice.support.ShopRows;
import com.carservice.support.Team;
import com.carservice.support.TestFiles;
import com.carservice.support.TestShops;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

@IntegrationTest
class AttachmentIT {

    private static final int TEN_MEGABYTES = 10 * 1024 * 1024;
    private static final int THIRTY_DAYS = 30 * 24;
    private static final long GIGABYTE = 1024L * 1024 * 1024;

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

    private Session owner;
    private UUID car;

    @BeforeEach
    void openAShop() {
        owner = shops.registerOwner();
        car = shops.addVehicle(owner);
    }

    @Test
    void storesAFileOfAJobAndShowsItAtASignedAddress() {
        UUID work = shops.addWork(owner, car);
        byte[] photo = TestFiles.jpeg();

        ApiResponse stored = api.post("/uploads/attachments?kind=BEFORE&fileName=fata.jpg&vehicleId=" + car
                        + "&serviceRecordId=" + work)
                .as(owner)
                .file("image/jpeg", photo)
                .send()
                .expect(201);

        JsonNode file = stored.json();
        assertThat(file.propertyNames())
                .containsExactlyInAnyOrder(
                        "id",
                        "vehicleId",
                        "serviceRecordId",
                        "kind",
                        "fileName",
                        "contentType",
                        "sizeBytes",
                        "uploadedBy",
                        "createdAt",
                        "url");
        assertThat(file.get("vehicleId").stringValue()).isEqualTo(car.toString());
        assertThat(file.get("serviceRecordId").stringValue()).isEqualTo(work.toString());
        assertThat(file.get("kind").stringValue()).isEqualTo("BEFORE");
        assertThat(file.get("contentType").stringValue()).isEqualTo("image/jpeg");
        assertThat(file.get("sizeBytes").intValue()).isEqualTo(photo.length);
        assertThat(file.get("uploadedBy").toString())
                .isEqualTo("{\"id\":\"" + owner.userId() + "\",\"fullName\":\"Ștefan Moldovan\"}");
        assertThat(SharedStorage.objectsOf(owner.shopId())).containsExactly(owner.shopId() + "/" + stored.id());
        String url = file.get("url").stringValue();
        assertThat(url).contains("/" + owner.shopId() + "/" + stored.id() + "?", "X-Amz-Expires=300");
        Download shown = Download.from(url);
        assertThat(shown.status()).isEqualTo(200);
        assertThat(shown.contentType()).isEqualTo("image/jpeg");
        assertThat(shown.content()).isEqualTo(photo);
        assertThat(files("?vehicleId=" + car).get(0).get("id")).isEqualTo(file.get("id"));
    }

    @Test
    void opensNothingButTheOneFileOfAnAddress() {
        String first = shops.addFile(owner, car).toString();
        String second = shops.addFile(owner, car).toString();
        String url = files("?vehicleId=" + car).get(0).get("url").stringValue();

        assertThat(Download.from(url).status()).isEqualTo(200);
        assertThat(Download.from(url.replace(second, first)).status()).isEqualTo(403);
        assertThat(Download.from(url.replace("X-Amz-Expires=300", "X-Amz-Expires=3000"))
                        .status())
                .isEqualTo(403);
        assertThat(Download.from(url + "&response-content-type=text%2Fhtml").status())
                .isEqualTo(403);
        assertThat(Download.from(url.substring(0, url.indexOf('?'))).status()).isEqualTo(403);
    }

    /** What the file is called, by its name or its sender, never counts. Neither does what follows a wrong beginning. */
    private static Stream<Arguments> wrongFiles() {
        byte[] page = TestFiles.text("<html><script>alert(document.domain)</script></html>");
        byte[] drawing = TestFiles.text("<svg xmlns=\"http://www.w3.org/2000/svg\" onload=\"alert(1)\"/>");
        return Stream.of(
                Arguments.argumentSet("a page called photo.jpg", "image/jpeg", page),
                Arguments.argumentSet("a page called PDF", "application/pdf", page),
                Arguments.argumentSet("a drawing with a script", "image/png", drawing),
                Arguments.argumentSet("a PDF called PNG", "image/png", TestFiles.pdf()),
                Arguments.argumentSet("a PNG called JPEG", "image/jpeg", TestFiles.png()),
                Arguments.argumentSet("a page before a photo", "image/jpeg", TestFiles.joined(page, TestFiles.jpeg())),
                Arguments.argumentSet(
                        "a page before a PDF", "application/pdf", TestFiles.joined(page, TestFiles.pdf())),
                Arguments.argumentSet("two bytes of a photo", "image/jpeg", Arrays.copyOf(TestFiles.jpeg(), 2)),
                Arguments.argumentSet("nothing", "image/jpeg", new byte[0]),
                Arguments.argumentSet(
                        "a photo with a virus",
                        "image/jpeg",
                        TestFiles.joined(TestFiles.jpeg(), TestFiles.text("VIRUS"))));
    }

    @ParameterizedTest
    @MethodSource("wrongFiles")
    void storesNothingThatIsNotWhatItIsCalledOrHasAVirus(String contentType, byte[] content) {
        List<String> before = rows.of(owner.shopId());

        upload(owner, "photo.jpg", contentType, content).expectError(400, "FILE_NOT_ACCEPTED");

        assertNothingStored(before);
    }

    @ParameterizedTest
    @ValueSource(strings = {"image/svg+xml", "text/html", "image/gif", "application/json", "multipart/form-data"})
    void takesNoOtherTypes(String contentType) {
        upload(owner, "photo.jpg", contentType, TestFiles.jpeg()).expectError(415, "UNSUPPORTED_MEDIA_TYPE");
    }

    @Test
    void takesTenMegabytesAndNotAByteMore() {
        upload(owner, "mare.jpg", "image/jpeg", TestFiles.jpegOf(TEN_MEGABYTES)).expect(201);
        byte[] larger = TestFiles.jpegOf(TEN_MEGABYTES + 1);
        List<String> before = rows.of(owner.shopId());

        upload(owner, "mare.jpg", "image/jpeg", larger).expectError(413, "PAYLOAD_TOO_LARGE");
        api.post(pathFor("mare.jpg"))
                .as(owner)
                .chunkedFile("image/jpeg", larger)
                .send()
                .expectError(413, "PAYLOAD_TOO_LARGE");

        assertThat(rows.of(owner.shopId())).isEqualTo(before);
    }

    /** It is only text to read: not a part of a path, a key, an address or a header. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "../../../etc/passwd",
                "..\\..\\boot.ini",
                "a\"; filename=\"b.html",
                "a\r\nSet-Cookie: x=y",
                "poza\u202egpj.exe",
                "<img src=x onerror=alert(1)>.jpg",
                "Factură nr. 12/2026 – plăcuțe.pdf"
            })
    void keepsAnyNameAsTextAndNowhereElse(String name) {
        ApiResponse stored = upload(owner, name, "image/jpeg", TestFiles.jpeg()).expect(201);

        assertThat(stored.json().get("fileName").stringValue()).isEqualTo(name);
        assertThat(SharedStorage.objectsOf(owner.shopId())).containsExactly(owner.shopId() + "/" + stored.id());
        assertThat(stored.json().get("url").stringValue())
                .doesNotContain("passwd", "boot", "filename", "Cookie", "poza", "img", "Factur");
        assertThat(stored.headers().map().toString()).doesNotContain("passwd", "filename", "x=y", "poza");
    }

    @Test
    void namesAParameterThatIsWrong() {
        for (var wrong : Map.of(
                        "fileName=a.jpg",
                        "vehicleId REQUIRED",
                        "vehicleId=" + car,
                        "fileName REQUIRED",
                        "fileName=%20&vehicleId=" + car,
                        "fileName REQUIRED",
                        "fileName=" + "a".repeat(201) + "&vehicleId=" + car,
                        "fileName TOO_LONG",
                        "fileName=a.jpg&kind=before&vehicleId=" + car,
                        "kind INVALID_VALUE",
                        "fileName=a.jpg&vehicleId=1",
                        "vehicleId INVALID_FORMAT",
                        "fileName=a.jpg&serviceRecordId=1&vehicleId=" + car,
                        "serviceRecordId INVALID_FORMAT")
                .entrySet()) {
            api.post("/uploads/attachments?" + wrong.getKey())
                    .as(owner)
                    .file("image/jpeg", TestFiles.jpeg())
                    .send()
                    .expectError(400, "VALIDATION_FAILED", wrong.getValue());
        }
    }

    @Test
    void refusesAJobOfAnotherVehicle() {
        UUID work = shops.addWork(owner, shops.addVehicle(owner));
        List<String> before = rows.of(owner.shopId());

        api.post(pathFor("a.jpg") + "&serviceRecordId=" + work)
                .as(owner)
                .file("image/jpeg", TestFiles.jpeg())
                .send()
                .expectError(404, "SERVICE_RECORD_NOT_FOUND");

        assertNothingStored(before);
    }

    @Test
    void storesNothingWhileTheScannerIsSilent() {
        List<String> before = rows.of(owner.shopId());

        // Larger than what waits in the connection, so that the sender is stuck and not only without an answer.
        clamd.whileSilent(() -> {
            upload(owner, "a.jpg", "image/jpeg", TestFiles.jpegOf(TEN_MEGABYTES))
                    .expectError(503, "UPLOADS_UNAVAILABLE");
            assertTheRestWorks();
        });

        assertNothingStored(before);
        upload(owner, "a.jpg", "image/jpeg", TestFiles.jpeg()).expect(201);
    }

    /** Whatever is not a clear yes is a no. */
    @ParameterizedTest
    @ValueSource(
            strings = {"INSTREAM size limit exceeded. ERROR", "", "stream: OK\nstream: OK", "OK", "UNKNOWN COMMAND"})
    void storesNothingThatTheScannerCouldNotScan(String answer) {
        List<String> before = rows.of(owner.shopId());

        clamd.whileAnswering(
                answer,
                () -> upload(owner, "a.jpg", "image/jpeg", TestFiles.jpeg()).expectError(503, "UPLOADS_UNAVAILABLE"));

        assertNothingStored(before);
    }

    @Test
    void savesNothingWhileTheStorageIsSilentAndEverythingElseWorks() {
        shops.addFile(owner, car);
        List<String> before = rows.of(owner.shopId());

        SharedStorage.whileSilent(() -> {
            upload(owner, "a.jpg", "image/jpeg", TestFiles.jpegOf(TEN_MEGABYTES))
                    .expectError(503, "UPLOADS_UNAVAILABLE");
            assertTheRestWorks();
            assertThat(files("?vehicleId=" + car)).hasSize(1);
        });

        // Except when the photo has to go, in case the storage did get it.
        assertThat(rows.of(owner.shopId()))
                .filteredOn(row -> !row.startsWith("stored_object_deletions"))
                .isEqualTo(before);
        // Nobody knows how much of it arrived.
        assertThat(scheduledDeletions(owner.shopId())).hasSize(1);
    }

    @Test
    void refusesWhatIsMoreThanTheShopMayHave() {
        addRowsOf(5L * GIGABYTE - TestFiles.jpeg().length);
        List<String> before = rows.of(owner.shopId());

        upload(owner, "a.jpg", "image/jpeg", TestFiles.jpegOf(TestFiles.jpeg().length + 1))
                .expectError(409, "STORAGE_FULL");
        assertNothingStored(before);

        // The last place, for two at once.
        List<Integer> answers = Race.of(2, () -> upload(owner, "a.jpg", "image/jpeg", TestFiles.jpeg())).stream()
                .map(ApiResponse::status)
                .toList();
        assertThat(answers).containsExactlyInAnyOrder(201, 409);
        // Another shop has its own.
        Session neighbour = shops.registerOwner();
        shops.addFile(neighbour, shops.addVehicle(neighbour));
    }

    @Test
    void hasRoomForAFileOfTheSameSizeAsOneThatWasJustDeleted() {
        UUID file = shops.addFile(owner, car);
        addRowsOf(5L * GIGABYTE - TestFiles.jpeg().length);
        upload(owner, "a.jpg", "image/jpeg", TestFiles.jpeg()).expectError(409, "STORAGE_FULL");

        delete(owner, file).expect(204);

        upload(owner, "a.jpg", "image/jpeg", TestFiles.jpeg()).expect(201);
    }

    /** Whoever uploads and deletes in a loop would otherwise fill the storage. */
    @Test
    void refusesUploadsWhileTooMuchOfTheShopWaitsToBeDeleted() {
        UUID file = shops.addFile(owner, car);
        addRowsOf(4L * GIGABYTE);
        addWaiting(9L * GIGABYTE);
        upload(owner, "a.jpg", "image/jpeg", TestFiles.jpeg()).expect(201);
        uploadLogo().expect(200);

        addWaiting(GIGABYTE);
        List<String> before = rows.of(owner.shopId());
        int scanned = clamd.scanned();

        upload(owner, "a.jpg", "image/jpeg", TestFiles.jpeg()).expectError(409, "STORAGE_FULL");
        uploadLogo().expectError(409, "STORAGE_FULL");
        assertThat(clamd.scanned()).isEqualTo(scanned);
        assertThat(rows.of(owner.shopId())).isEqualTo(before);
        delete(owner, file).expect(204);
        api.delete("/shop/logo").as(owner).send().expect(204);
        Session neighbour = shops.registerOwner();
        shops.addFile(neighbour, shops.addVehicle(neighbour));

        // Thirty days later the job has deleted them.
        jdbc.sql("DELETE FROM stored_object_deletions WHERE shop_id = ?")
                .param(owner.shopId())
                .update();
        upload(owner, "a.jpg", "image/jpeg", TestFiles.jpeg()).expect(201);
    }

    /** What is kept of a deleted file is enough to count it, and for an erasure to find it. */
    @Test
    void notesTheSizeAndTheVehicleOfADeletedFile() {
        delete(owner, shops.addFile(owner, car)).expect(204);
        uploadLogo().expect(200);
        uploadLogo().expect(200);

        assertThat(jdbc.sql("""
                                SELECT concat_ws(' ', vehicle_id, size_bytes) FROM stored_object_deletions
                                WHERE shop_id = ? ORDER BY vehicle_id NULLS LAST""").param(owner.shopId()).query(String.class).list())
                .containsExactly(car + " " + TestFiles.jpeg().length, String.valueOf(1024 * 1024));
    }

    @Test
    void listsTheNewestFirstAndCanLookAtOneJob() {
        UUID work = shops.addWork(owner, car);
        UUID ofTheCar = shops.addFile(owner, car);
        UUID ofTheJob = api.post(pathFor("a.pdf") + "&serviceRecordId=" + work)
                .as(owner)
                .file("application/pdf", TestFiles.pdf())
                .send()
                .expect(201)
                .id();
        shops.addFile(owner, shops.addVehicle(owner));

        ApiResponse all =
                api.get("/attachments?vehicleId=" + car).as(owner).send().expect(200);
        assertThat(all.items("id")).containsExactly(ofTheJob.toString(), ofTheCar.toString());
        assertThat(api.get("/attachments?vehicleId=" + car + "&serviceRecordId=" + work)
                        .as(owner)
                        .send()
                        .expect(200)
                        .items("id"))
                .containsExactly(ofTheJob.toString());
        JsonNode second = api.get("/attachments?size=1&page=1&vehicleId=" + car)
                .as(owner)
                .send()
                .expect(200)
                .json();
        assertThat(second.get("totalItems").intValue()).isEqualTo(2);
        assertThat(second.get("items").get(0).get("id").stringValue()).isEqualTo(ofTheCar.toString());
    }

    @Test
    void letsAMechanicDeleteOnlyWhatTheyHaveSent() {
        Team team = shops.registerTeam();
        UUID vehicle = shops.addVehicle(team.owner());
        UUID ofTheOwner = shops.addFile(team.owner(), vehicle);
        UUID ofTheMechanic = shops.addFile(team.mechanic(), vehicle);
        UUID another = shops.addFile(team.mechanic(), vehicle);

        delete(team.mechanic(), ofTheOwner).expectError(403, "FORBIDDEN");
        delete(team.mechanic(), ofTheMechanic).expect(204);
        delete(team.mechanic(), ofTheMechanic).expectError(404, "ATTACHMENT_NOT_FOUND");
        delete(team.owner(), another).expect(204);

        assertThat(api.get("/attachments?vehicleId=" + vehicle)
                        .as(team.readOnly())
                        .send()
                        .expect(200)
                        .items("id"))
                .containsExactly(ofTheOwner.toString());
        // The files themselves stay as long as a backup that may name them.
        assertThat(SharedStorage.objectsOf(team.owner().shopId())).hasSize(3);
        assertThat(scheduledDeletions(team.owner().shopId())).containsExactly(THIRTY_DAYS, THIRTY_DAYS);
        assertThat(jdbc.sql("""
                                SELECT action FROM audit_log WHERE shop_id = ? AND subject_type = 'ATTACHMENT'
                                ORDER BY occurred_at""")
                        .param(team.owner().shopId())
                        .query(String.class)
                        .list())
                .containsExactly("CREATED", "CREATED", "CREATED", "DELETED", "DELETED");
    }

    @Test
    void logsWhatWasStoredWithoutTheNameOfTheFile() {
        UUID id = upload(owner, "Pavel_Străinescu.jpg", "image/jpeg", TestFiles.jpeg())
                .expect(201)
                .id();

        String entry = api.get("/audit-log?subjectId=" + id)
                .as(owner)
                .send()
                .expect(200)
                .json()
                .get("items")
                .get(0)
                .get("changes")
                .toString();

        assertThat(entry)
                .contains(
                        "{\"field\":\"vehicleId\",\"after\":\"" + car + "\"}",
                        "{\"field\":\"kind\",\"after\":\"OTHER\"}",
                        "{\"field\":\"fileName\"}",
                        "{\"field\":\"contentType\",\"after\":\"image/jpeg\"}",
                        "{\"field\":\"sizeBytes\",\"after\":\"" + TestFiles.jpeg().length + "\"}")
                .doesNotContain("Pavel");
    }

    @Test
    void deletesTheFilesOfAJobWithTheJobAndAllOthersWithTheVehicle() {
        UUID work = shops.addWork(owner, car);
        UUID ofTheCar = shops.addFile(owner, car);
        api.post(pathFor("a.jpg") + "&serviceRecordId=" + work)
                .as(owner)
                .file("image/jpeg", TestFiles.jpeg())
                .send()
                .expect(201);
        UUID other = shops.addVehicle(owner);
        shops.addFile(owner, other);

        api.delete("/service-records/" + work).as(owner).send().expect(204);

        assertThat(files("?vehicleId=" + car))
                .singleElement()
                .satisfies(file -> assertThat(file.get("id").stringValue()).isEqualTo(ofTheCar.toString()));
        assertThat(scheduledDeletions(owner.shopId())).containsExactly(THIRTY_DAYS);

        api.delete("/vehicles/" + car).as(owner).send().expect(204);

        assertThat(files("?vehicleId=" + car)).isEmpty();
        assertThat(files("?vehicleId=" + other)).hasSize(1);
        assertThat(scheduledDeletions(owner.shopId())).containsExactly(THIRTY_DAYS, THIRTY_DAYS);
    }

    /** Otherwise the file would belong to something that nobody can open or delete any more. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void leavesNoFileOnACarThatIsDeletedMeanwhile(boolean deletionFirst) {
        Supplier<ApiResponse> delete =
                () -> api.delete("/vehicles/" + car).as(owner).send().expect(204);
        Supplier<ApiResponse> upload = () -> upload(owner, "a.jpg", "image/jpeg", TestFiles.jpeg());

        List<ApiResponse> answers =
                queue.at("vehicles", car, deletionFirst ? List.of(delete, upload) : List.of(upload, delete));

        if (deletionFirst) {
            answers.getLast().expectError(404, "VEHICLE_NOT_FOUND");
        }
        assertThat(rows.of(owner.shopId())).noneMatch(row -> row.startsWith("attachments"));
        assertThat(scheduledDeletions(owner.shopId())).singleElement().isEqualTo(deletionFirst ? 1 : THIRTY_DAYS);
    }

    private void assertTheRestWorks() {
        api.get("/vehicles").as(owner).send().expect(200);
        api.get("/shop").as(owner).send().expect(200);
    }

    private void assertNothingStored(List<String> before) {
        assertThat(rows.of(owner.shopId())).isEqualTo(before);
        assertThat(SharedStorage.objectsOf(owner.shopId())).isEmpty();
        assertThat(scheduledDeletions(owner.shopId())).isEmpty();
    }

    /** How many hours each of them still has. */
    private List<Integer> scheduledDeletions(UUID shop) {
        return jdbc.sql("""
                        SELECT round(extract(epoch FROM due_at - now()) / 3600)
                        FROM stored_object_deletions WHERE object_key LIKE ? || '/%' ORDER BY due_at""").param(shop.toString()).query(Integer.class).list();
    }

    /** Files that are only counted. */
    private void addRowsOf(long bytes) {
        for (long rest = bytes; rest > 0; rest -= Integer.MAX_VALUE) {
            jdbc.sql("""
                            INSERT INTO attachments (id, shop_id, vehicle_id, kind, file_name, content_type, size_bytes,
                                                     uploaded_by, created_at)
                            VALUES (gen_random_uuid(), ?, ?, 'OTHER', 'x', 'image/png', ?, ?, now())""")
                    .params(owner.shopId(), car, (int) Math.min(rest, Integer.MAX_VALUE), owner.userId())
                    .update();
        }
    }

    /** Deleted files that are only counted. */
    private void addWaiting(long bytes) {
        for (long rest = bytes; rest > 0; rest -= Integer.MAX_VALUE) {
            jdbc.sql("""
                            INSERT INTO stored_object_deletions (object_key, due_at, shop_id, size_bytes)
                            VALUES (? || '/' || gen_random_uuid(), now() + interval '30 days', ?, ?)""")
                    .params(owner.shopId().toString(), owner.shopId(), (int) Math.min(rest, Integer.MAX_VALUE))
                    .update();
        }
    }

    private ApiResponse uploadLogo() {
        return api.put("/uploads/logo")
                .as(owner)
                .file("image/png", TestFiles.png())
                .send();
    }

    private String pathFor(String fileName) {
        return "/uploads/attachments?vehicleId=" + car + "&fileName=" + encoded(fileName);
    }

    private ApiResponse upload(Session caller, String fileName, String contentType, byte[] content) {
        return api.post(pathFor(fileName)).as(caller).file(contentType, content).send();
    }

    private ApiResponse delete(Session caller, UUID id) {
        return api.delete("/attachments/" + id).as(caller).send();
    }

    private List<JsonNode> files(String query) {
        return api.get("/attachments" + query)
                .as(owner)
                .send()
                .expect(200)
                .json()
                .get("items")
                .valueStream()
                .toList();
    }
}
