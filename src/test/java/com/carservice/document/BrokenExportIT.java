package com.carservice.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.carservice.support.RunningJar;
import com.carservice.support.Session;
import com.carservice.support.SharedPostgres;
import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** An export whose database goes away in the middle. The client has half of the file by then. */
class BrokenExportIT {

    private static final String END_OF_THE_ANSWER = "\r\n0\r\n\r\n";

    @Test
    void neverPassesHalfAFileOffAsAllOfIt() throws IOException {
        try (var jar = new RunningJar("broken_export", Map.of())) {
            Session owner = jar.shops().registerOwner();
            jar.jdbc().sql("""
                            INSERT INTO customers (id, shop_id, name, notes, version, created_at, updated_at)
                            SELECT gen_random_uuid(), ?, 'Ana ' || n, repeat('x', 2000), 0, now(), now()
                            FROM generate_series(1, 40000) AS n""").param(owner.shopId()).update();

            String received = readSlowly(jar, "broken_export", owner, "/exports/customers.csv");

            assertThat(received).startsWith("HTTP/1.1 200").contains("Ana 1").doesNotContain(END_OF_THE_ANSWER);
            assertLoggedOnce(jar);
        }
    }

    @Test
    void neverPassesHalfACustomerOffAsAllOfThem() throws IOException {
        try (var jar = new RunningJar("broken_customer", Map.of())) {
            Session owner = jar.shops().registerOwner();
            UUID customer = jar.shops().addCustomer(owner, "Ana Pop");
            UUID car = jar.shops().addVehicle(owner, customer);
            jar.jdbc().sql("""
                            INSERT INTO service_records (id, shop_id, vehicle_id, mechanic_id, service_date, mileage_km,
                                                         description, status, total, version, created_at, updated_at)
                            SELECT gen_random_uuid(), ?, ?, ?, DATE '2026-01-15', 1, repeat('x', 4000), 'DONE', 0, 0,
                                   now(), now()
                            FROM generate_series(1, 10000)""").params(owner.shopId(), car, owner.userId()).update();

            String received = readSlowly(jar, "broken_customer", owner, "/customers/" + customer + "/export");

            assertThat(received)
                    .startsWith("HTTP/1.1 200")
                    .contains("\"shopName\":\"Atelier Nord\"", "xxxx")
                    .doesNotContain(END_OF_THE_ANSWER);
            assertLoggedOnce(jar);
        }
    }

    /** Not the errors of the jobs, which miss their database too if this machine is slow. */
    private static void assertLoggedOnce(RunningJar jar) throws IOException {
        assertThat(jar.log())
                .filteredOn(line -> line.contains("Unexpected error in the middle"))
                .hasSize(1);
    }

    /** The connection is full after some megabytes, so the API waits in the middle until this goes on. */
    private static String readSlowly(RunningJar jar, String database, Session owner, String path) throws IOException {
        try (var socket = new Socket("localhost", jar.port())) {
            socket.getOutputStream()
                    .write(("GET /api/v1" + path + " HTTP/1.1\r\nHost: localhost\r\nAuthorization: Bearer "
                                    + owner.accessToken() + "\r\n\r\n")
                            .getBytes(StandardCharsets.US_ASCII));
            InputStream answer = socket.getInputStream();
            byte[] beginning = answer.readNBytes(100_000);
            waitUntilNobodyHoldsATransaction(jar, database);
            SharedPostgres.dropDatabase(database);
            var rest = new StringBuilder(new String(beginning, StandardCharsets.UTF_8));
            try {
                rest.append(new String(answer.readAllBytes(), StandardCharsets.UTF_8));
            } catch (IOException e) {
                // Closed in the middle, which is one of the two ways to say so.
                rest.append(e.getMessage());
            }
            return rest.toString();
        }
    }

    /** Between two parts, so a client that reads slowly keeps nothing from the others. */
    private static void waitUntilNobodyHoldsATransaction(RunningJar jar, String database) {
        await().atMost(Duration.ofSeconds(20))
                .during(Duration.ofSeconds(1))
                .until(() ->
                        jar.jdbc().sql("""
                                        SELECT count(*) FROM pg_stat_activity
                                         WHERE datname = ? AND pid <> pg_backend_pid() AND state <> 'idle'""").param(database).query(Long.class).single() == 0);
    }
}
