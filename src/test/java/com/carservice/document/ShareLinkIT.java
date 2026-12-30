package com.carservice.document;

import static com.carservice.support.Bodies.link;
import static com.carservice.support.Bodies.newShareLink;
import static com.carservice.support.Bodies.newWork;
import static com.carservice.support.Bodies.ownerChange;
import static com.carservice.support.Bodies.shopChange;
import static com.carservice.support.Bodies.with;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiClient;
import com.carservice.support.ApiResponse;
import com.carservice.support.Download;
import com.carservice.support.IntegrationTest;
import com.carservice.support.PdfFile;
import com.carservice.support.RowQueue;
import com.carservice.support.Session;
import com.carservice.support.ShopRows;
import com.carservice.support.TestClock;
import com.carservice.support.TestFiles;
import com.carservice.support.TestShops;
import com.carservice.tenancy.ShopToken;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

@IntegrationTest
class ShareLinkIT {

    /** The customer, their data, the mechanic and everything that is written for the shop alone. */
    private static final String[] SECRETS = {
        "Străinescu", "0700 000 102", "ana.pop@client.test", "Strada Horea", "Sună după ora 16", "Ioana Rusu",
        "Cheia de rezervă", "fata.jpg", "RO12345678", "gri", "2027-05-14", "180.50"
    };

    @Autowired
    private ApiClient api;

    @Autowired
    private TestShops shops;

    @Autowired
    private ShopRows rows;

    @Autowired
    private RowQueue queue;

    @Autowired
    private TestClock clock;

    @Autowired
    private JdbcClient jdbc;

    private Session owner;
    private Session mechanic;
    private UUID customer;
    private UUID car;
    private UUID work;

    @BeforeEach
    void openAShopWithWork() {
        owner = shops.registerOwner();
        mechanic = shops.addColleague(owner, "MECHANIC");
        customer = shops.addCustomer(owner, "Străinescu Pavel");
        car = shops.addVehicle(owner, customer);
        work = shops.addWork(mechanic, car);
    }

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @Test
    void showsStrangersTheWorkAndNothingAboutAnyone() {
        api.put("/shop")
                .as(owner)
                .json(with(shopChange(0), "language", "RO"))
                .send()
                .expect(200);
        api.put("/uploads/logo")
                .as(owner)
                .file("image/png", TestFiles.png())
                .send()
                .expect(200);
        shops.addFile(mechanic, car);
        addWork("IN_PROGRESS", "Ambreiaj patinează");
        String token = shops.share(mechanic, car);

        ApiResponse page = open(token).expect(200);
        PdfFile pdf = PdfFile.of(download(token, "").expect(200).content());

        JsonNode report = page.json();
        assertThat(report.propertyNames())
                .containsExactlyInAnyOrder("shop", "vehicle", "jobs", "currency", "language", "expiresAt");
        assertThat(report.get("shop").propertyNames())
                .containsExactlyInAnyOrder("name", "phone", "email", "website", "address", "city", "logoUrl");
        assertThat(report.get("vehicle").propertyNames())
                .containsExactlyInAnyOrder("licensePlate", "vin", "brand", "model", "year", "engine", "fuel");
        assertThat(report.get("jobs")).hasSize(1);
        assertThat(report.get("jobs").get(0).propertyNames())
                .containsExactlyInAnyOrder("serviceDate", "mileageKm", "description", "warrantyNote", "lines", "total");
        assertThat(report.get("jobs").get(0).get("lines")).hasSize(2);
        assertThat(Download.from(report.get("shop").get("logoUrl").stringValue())
                        .status())
                .isEqualTo(200);
        assertThat(pdf.text())
                .contains("Atelier Nord Plus", "Înlocuit distribuția", "Total 1.980,50 lei", "Garanție 12 luni");
        assertThat(pdf.pictures()).isOne();
        for (String shown : List.of(page.text(), pdf.text(), pdf.metadata())) {
            assertThat(shown).doesNotContain(SECRETS).doesNotContain("Ambreiaj", owner.email(), mechanic.email());
        }
        assertThat(page.text())
                .doesNotContain(
                        owner.shopId().toString() + "\"",
                        customer.toString(),
                        car.toString(),
                        work.toString(),
                        mechanic.userId().toString());
        assertThat(PdfFile.of(download(token, "?language=EN").expect(200).content())
                        .text())
                .contains("Service history");
    }

    @Test
    void showsOneJobAloneOnceItIsFinished() {
        UUID other = addWork("DRAFT", "Ambreiaj patinează");
        String token = tokenOf(createLink(with(newShareLink(car), "serviceRecordId", other)));

        assertThat(open(token).expect(200).json().get("jobs")).isEmpty();
        assertThat(PdfFile.of(download(token, "").expect(200).content()).text())
                .contains("Raport de lucrare", "Nu există încă lucrări terminate.")
                .doesNotContain("Ambreiaj");

        jdbc.sql("UPDATE service_records SET status = 'DONE' WHERE id = ?")
                .param(other)
                .update();

        JsonNode jobs = open(token).expect(200).json().get("jobs");
        assertThat(jobs).hasSize(1);
        assertThat(jobs.get(0).get("description").stringValue()).isEqualTo("Ambreiaj patinează");
    }

    @Test
    void storesOnlyTheHashAndShowsTheTokenOnce() {
        JsonNode created = createLink(newShareLink(car));
        String token = tokenOf(created);

        assertThat(created.get("url").stringValue()).isEqualTo("https://carservice.test/s#" + token);
        assertThat(String.join("\n", rows.of(owner.shopId()))).doesNotContain(token, token.substring(24));
        JsonNode listed = list().get("items").get(0);
        assertThat(listed).isEqualTo(created.get("link"));
        assertThat(listed.propertyNames()).containsExactlyInAnyOrder("id", "vehicleId", "createdAt", "expiresAt");
        assertThat(api.get("/audit-log?subjectId=" + listed.get("id").stringValue())
                        .as(owner)
                        .send()
                        .expect(200)
                        .json()
                        .get("items")
                        .get(0)
                        .get("changes")
                        .toString())
                .isEqualTo("[{\"field\":\"vehicleId\",\"after\":\"" + car + "\"},{\"field\":\"expiresAt\",\"after\":\""
                        + listed.get("expiresAt").stringValue() + "\"}]");
    }

    @Test
    void stopsWhenItIsWithdrawn() {
        assertStops(() -> api.delete(
                        "/share-links/" + list().get("items").get(0).get("id").stringValue())
                .as(mechanic)
                .send()
                .expect(204));
        assertThat(api.get("/audit-log?action=DELETED")
                        .as(owner)
                        .send()
                        .expect(200)
                        .items("subject"))
                .containsExactly("SHARE_LINK");
    }

    @Test
    void stopsWhenItExpires() {
        assertStops(() -> clock.advance(Duration.ofDays(30)));
    }

    @Test
    void stopsWhenTheVehicleIsDeleted() {
        assertStops(() -> api.delete("/vehicles/" + car).as(owner).send().expect(204));
        assertThat(linksInTheDatabase()).isZero();
    }

    /** An early release knew no links, and left them behind when it deleted a vehicle. */
    @Test
    void stopsWhenTheVehicleIsDeletedWithoutItsLinks() {
        assertStops(() -> jdbc.sql("UPDATE vehicles SET deleted_at = now() WHERE id = ?")
                .param(car)
                .update());
    }

    @Test
    void stopsWhenTheVehicleGetsAnotherOwner() {
        UUID buyer = shops.addCustomer(owner, "Dan Rus");
        assertStops(() -> changeOwner(buyer, "TRANSFER", 0));
        assertThat(api.get("/audit-log?action=DELETED")
                        .as(owner)
                        .send()
                        .expect(200)
                        .items("subject"))
                .as("the entry about the new owner stands for the links")
                .isEmpty();
    }

    @Test
    void goesOnWorkingWhenAWrongOwnerIsCorrected() {
        String token = shops.share(owner, car);

        changeOwner(shops.addCustomer(owner, "Dan Rus"), "CORRECTION", 0);

        open(token).expect(200);
    }

    @Test
    void stopsWhileTheShopIsSuspended() {
        String token = shops.share(owner, car);
        assertThatNobodyCanTell(token, () -> setShopStatus("SUSPENDED"));

        setShopStatus("ACTIVE");
        open(token).expect(200);
    }

    @Test
    void stopsWhenItsJobIsDeleted() {
        String history = shops.share(owner, car);
        String job = tokenOf(createLink(with(newShareLink(car), "serviceRecordId", work)));

        assertThatNobodyCanTell(
                job,
                () -> api.delete("/service-records/" + work).as(owner).send().expect(204));

        assertThat(open(history).expect(200).json().get("jobs")).isEmpty();
        assertThat(list().get("totalItems").intValue()).isEqualTo(1);
    }

    /** Whoever makes the link first loses it, and whoever comes later shares the car of the new owner. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void leavesNoLinkFromBeforeATransferThatHappensMeanwhile(boolean linkFirst) {
        UUID buyer = shops.addCustomer(owner, "Dan Rus");
        Supplier<ApiResponse> link =
                () -> api.post("/share-links").as(owner).json(newShareLink(car)).send();
        Supplier<ApiResponse> transfer = () -> changeOwner(buyer, "TRANSFER", 0);

        List<ApiResponse> answers =
                queue.at("vehicles", car, linkFirst ? List.of(link, transfer) : List.of(transfer, link));

        String token = tokenOf(answers.get(linkFirst ? 0 : 1).expect(201).json());
        answers.get(linkFirst ? 1 : 0).expect(200);
        assertThat(linksInTheDatabase()).isEqualTo(linkFirst ? 0 : 1);
        open(token).expect(linkFirst ? 404 : 200);
    }

    private void assertStops(Runnable event) {
        assertThatNobodyCanTell(shops.share(owner, car), event);
    }

    /** The answer is the one for a token that somebody has made up, on the page and for the PDF. */
    private void assertThatNobodyCanTell(String token, Runnable event) {
        open(token).expect(200);
        String madeUp = ShopToken.generate(owner.shopId()).text();

        event.run();

        for (String unknown : List.of(token, madeUp, "x")) {
            assertThat(open(unknown).expectError(404, "LINK_NOT_VALID").textWithoutRequestId())
                    .isEqualTo(open(madeUp).textWithoutRequestId());
            download(unknown, "").expectError(404, "LINK_NOT_VALID");
        }
    }

    private ApiResponse open(String token) {
        return api.post("/share/report").json(link(token)).send();
    }

    private ApiResponse download(String token, String query) {
        return api.post("/share/report.pdf" + query).json(link(token)).send();
    }

    private JsonNode createLink(Map<String, Object> body) {
        return api.post("/share-links").as(owner).json(body).send().expect(201).json();
    }

    private static String tokenOf(JsonNode created) {
        String url = created.get("url").stringValue();
        return url.substring(url.indexOf('#') + 1);
    }

    private JsonNode list() {
        return api.get("/share-links?vehicleId=" + car)
                .as(owner)
                .send()
                .expect(200)
                .json();
    }

    private ApiResponse changeOwner(UUID to, String mode, int version) {
        return api.put("/vehicles/" + car + "/customer")
                .as(owner)
                .json(ownerChange(to, mode, version))
                .send()
                .expect(200);
    }

    private UUID addWork(String status, String description) {
        var body = with(with(newWork(car, mechanic.userId()), "status", status), "description", description);
        return api.post("/service-records")
                .as(mechanic)
                .json(body)
                .send()
                .expect(201)
                .id();
    }

    private void setShopStatus(String status) {
        jdbc.sql("UPDATE shops SET status = ? WHERE id = ?")
                .params(status, owner.shopId())
                .update();
    }

    private long linksInTheDatabase() {
        return jdbc.sql("SELECT count(*) FROM share_links WHERE shop_id = ?")
                .param(owner.shopId())
                .query(Long.class)
                .single();
    }
}
