package com.carservice.document;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.RunningJar;
import com.carservice.support.Session;
import com.carservice.support.SharedPostgres;
import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Map;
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

            String received = readSlowly(jar, owner);

            assertThat(received).startsWith("HTTP/1.1 200").contains("Ana 1").doesNotContain(END_OF_THE_ANSWER);
            // Not those of the jobs, which miss their database too if this machine is slow.
            assertThat(jar.log())
                    .filteredOn(line -> line.contains("Unexpected error in the middle"))
                    .hasSize(1);
        }
    }

    /** The connection is full after some megabytes, so the API waits in the middle until this goes on. */
    private static String readSlowly(RunningJar jar, Session owner) throws IOException {
        try (var socket = new Socket("localhost", jar.port())) {
            socket.getOutputStream()
                    .write(("GET /api/v1/exports/customers.csv HTTP/1.1\r\nHost: localhost\r\nAuthorization: Bearer "
                                    + owner.accessToken() + "\r\n\r\n")
                            .getBytes(StandardCharsets.US_ASCII));
            InputStream answer = socket.getInputStream();
            byte[] beginning = answer.readNBytes(100_000);
            SharedPostgres.dropDatabase("broken_export");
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
}
