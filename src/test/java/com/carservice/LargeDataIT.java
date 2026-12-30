package com.carservice;

import static com.carservice.support.Bodies.link;
import static com.carservice.support.Bodies.ownerChange;
import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.ApiResponse;
import com.carservice.support.Race;
import com.carservice.support.RunningJar;
import com.carservice.support.Session;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import tools.jackson.databind.JsonNode;

/**
 * What one shop can pile up must not end the API for all others. All of them share its memory, which is small here, so
 * whatever is read as a whole ends the jar.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class LargeDataIT {

    /** More than there are parameters in a statement of PostgreSQL. */
    private static final int MANY = 100_000;

    private RunningJar jar;
    private Session owner;
    private UUID customer;
    private UUID car;

    @BeforeAll
    void startWithLittleMemory() throws IOException {
        jar = new RunningJar(
                "large_data",
                Map.of("JDK_JAVA_OPTIONS", "-Xmx160m -XX:+ExitOnOutOfMemoryError", "APP_DOCUMENTS_PDFSPERSHOP", "1"));
        owner = jar.shops().registerOwner();
    }

    @BeforeEach
    void addACar() {
        customer = jar.shops().addCustomer(owner, "Ana Pop");
        car = jar.shops().addVehicle(owner, customer);
    }

    @AfterAll
    void stop() {
        jar.close();
    }

    @Test
    void givesAwayAVehicleWithManyShareLinks() {
        insert("""
                INSERT INTO share_links (id, shop_id, vehicle_id, token_hash, created_by, created_at, expires_at)
                SELECT gen_random_uuid(), :shop, :car, md5('link ' || n), :user, now(), now() + interval '30 days'
                  FROM generate_series(1, :many) AS n""");
        UUID buyer = jar.shops().addCustomer(owner, "Dan Rus");

        jar.api()
                .put("/vehicles/" + car + "/customer")
                .as(owner)
                .json(ownerChange(buyer, "TRANSFER", 0))
                .send()
                .expect(200);

        assertThat(count("share_links WHERE vehicle_id = '" + car + "'")).isZero();
        assertThat(count("audit_log WHERE action = 'CUSTOMER_CHANGED'")).isOne();
        assertThat(count("audit_log WHERE action = 'DELETED' AND subject_type = 'SHARE_LINK'"))
                .isZero();
    }

    @Test
    void deletesAVehicleWithManyFiles() {
        insert("""
                INSERT INTO attachments (id, shop_id, vehicle_id, kind, file_name, content_type, size_bytes, uploaded_by,
                                         created_at)
                SELECT gen_random_uuid(), :shop, :car, 'OTHER', 'a.jpg', 'image/jpeg', 200, :user, now()
                  FROM generate_series(1, :many) AS n""");

        jar.api().delete("/vehicles/" + car).as(owner).send().expect(204);

        assertThat(count("attachments")).isZero();
        assertThat(count("stored_object_deletions WHERE vehicle_id = '" + car
                        + "' AND size_bytes = 200 AND due_at > now() + interval '29 days'"))
                .isEqualTo(MANY);
    }

    /** All of it is several times the memory. */
    @Test
    void exportsACustomerWithManyLongJobs() {
        addLongJobs(3000);

        JsonNode export = jar.api()
                .get("/customers/" + customer + "/export")
                .as(owner)
                .send()
                .expect(200)
                .json();

        assertThat(export.get("serviceRecords"))
                .hasSize(3000)
                .allMatch(job -> job.get("lines").size() == 50);
        assertThat(export.get("attachments")).isEmpty();
    }

    /** A page behind a share link needs no account. One of these takes some 40 MB, and here is room for two. */
    @Test
    void showsALongHistoryToManyStrangersAtOnce() {
        addLongJobs(500);
        String token = jar.shops().share(owner, car);

        List<ApiResponse> pages = Race.of(
                20, () -> jar.api().post("/share/report").json(link(token)).send());

        assertThat(pages).extracting(ApiResponse::status).contains(200).isSubsetOf(200, 429);
        assertThat(pages.stream().filter(page -> page.status() == 200))
                .allMatch(page -> page.json().get("jobs").size() == 500);
    }

    /** To several phones of a shop at once, as in the morning. */
    @Test
    void givesPhonesALargeCopy() {
        addLongJobs(501);
        insert("""
                INSERT INTO vehicles (id, shop_id, license_plate, brand, model, notes, version, created_at, updated_at)
                SELECT gen_random_uuid(), :shop, 'X' || n, 'Dacia', 'Logan', repeat('ț', 2000), 0, now(), now()
                  FROM generate_series(1, 5000) AS n""");
        jar.jdbc()
                .sql("UPDATE service_records SET status = 'IN_PROGRESS' WHERE vehicle_id = ?")
                .param(car)
                .update();

        List<ApiResponse> copies =
                Race.of(5, () -> jar.api().get("/offline-copy").as(owner).send());

        assertThat(copies).allSatisfy(copy -> {
            JsonNode content = copy.expect(200).json();
            assertThat(content.get("complete").booleanValue()).isFalse();
            assertThat(content.get("vehicles")).hasSize(5000);
            assertThat(content.get("serviceRecords")).hasSize(500);
        });
    }

    /** With 50 lines each, as many as a job can have. */
    private void addLongJobs(int howMany) {
        insert("""
                INSERT INTO service_records (id, shop_id, vehicle_id, mechanic_id, service_date, mileage_km, description,
                                             status, total, version, created_at, updated_at)
                SELECT gen_random_uuid(), :shop, :car, :user, DATE '2026-01-15', 1, repeat('ș', 4000), 'DONE', 0, 0,
                       now(), now()
                  FROM generate_series(1, %d) AS n""".formatted(howMany));
        insert("""
                INSERT INTO work_lines (id, shop_id, service_record_id, position, kind, description, quantity, unit_price)
                SELECT gen_random_uuid(), :shop, r.id, n, 'PART', repeat('ț', 200), 1, 0
                  FROM service_records r, generate_series(1, 50) AS n WHERE r.vehicle_id = :car""");
    }

    /** @param statement for the car of the shop, with :shop, :car, :user and :many */
    private void insert(String statement) {
        jar.jdbc()
                .sql(statement)
                .param("shop", owner.shopId())
                .param("car", car)
                .param("user", owner.userId())
                .param("many", MANY)
                .update();
    }

    private long count(String table) {
        return jar.jdbc().sql("SELECT count(*) FROM " + table).query(Long.class).single();
    }
}
