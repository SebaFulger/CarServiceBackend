package com.carservice.offline;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.carservice.support.ApiClient.Call;
import com.carservice.support.RunningJar;
import com.carservice.support.Session;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Phones that read slowly or stop in the middle, with one turn for the whole shop and far more than a socket holds. */
class SlowCopyIT {

    private static final Duration PATIENCE = Duration.ofSeconds(15);

    private static RunningJar jar;
    private static Session owner;
    private static UUID oldestCar;

    @BeforeAll
    static void openAShopWithManyCars() throws IOException {
        jar = new RunningJar(
                "slow_copy",
                Map.of(
                        "APP_OFFLINE_COPIESPERSHOP", "1",
                        "APP_OFFLINE_LONGESTCOPY", "4s",
                        "APP_OFFLINE_TURNTIMEOUT", "100ms"));
        owner = jar.shops().registerOwner();
        oldestCar = jar.shops().addVehicle(owner);
        jar.jdbc().sql("""
                        INSERT INTO vehicles (id, shop_id, license_plate, brand, model, notes, version, created_at, updated_at)
                        SELECT gen_random_uuid(), ?, 'X' || n, 'Dacia', 'Logan', repeat('ț', 2000), 0, now(),
                               now() + interval '1 minute'
                          FROM generate_series(1, 4000) AS n""").param(owner.shopId()).update();
    }

    @AfterAll
    static void stop() {
        jar.close();
    }

    @Test
    void givesTheTurnOfAPhoneThatHasGoneToTheNext() throws Exception {
        try (Socket phone = startReading()) {
            assertThat(copy().send().expectError(429, "RATE_LIMITED").header("Retry-After"))
                    .isEqualTo("10");
        }

        await().atMost(PATIENCE).until(() -> copy().send().status() == 200);
    }

    @Test
    void cutsOffAPhoneThatReadsTooSlowlyAndGivesItsTurnToTheNext() throws Exception {
        try (Socket phone = startReading()) {
            Thread.ofVirtual().start(() -> readSlowly(phone));

            await().atMost(PATIENCE).until(() -> copy().send().status() == 200);
        }
    }

    /** The phone gets some of it from before and some from after, so it has to be told next time. */
    @Test
    void sendsTheCopyAgainAfterAChangeThatWasSavedWhileItWasRead() throws Exception {
        String tag;
        try (Socket phone = startReading()) {
            tag = new String(phone.getInputStream().readNBytes(2_000), StandardCharsets.UTF_8)
                    .lines()
                    .filter(line -> line.startsWith("ETag: "))
                    .map(line -> line.substring("ETag: ".length()).trim())
                    .findFirst()
                    .orElseThrow();
            jar.jdbc()
                    .sql("UPDATE vehicles SET colour = 'verde', version = version + 1 WHERE id = ?")
                    .param(oldestCar)
                    .update();
        }

        await().atMost(PATIENCE)
                .untilAsserted(() -> assertThat(copy().header("If-None-Match", tag)
                                .send()
                                .expect(200)
                                .text())
                        .contains("verde"));
    }

    private static Call copy() {
        return jar.api().get("/offline-copy").as(owner);
    }

    /** Returns once the server has begun, with nearly everything still on its side. */
    private static Socket startReading() throws IOException {
        await().atMost(PATIENCE).until(() -> copy().send().status() == 200);
        var phone = new Socket();
        phone.setReceiveBufferSize(8_192);
        phone.connect(new InetSocketAddress("localhost", jar.port()));
        phone.getOutputStream()
                .write(("GET /api/v1/offline-copy HTTP/1.1\r\nHost: localhost\r\nAuthorization: Bearer "
                                + owner.accessToken() + "\r\n\r\n")
                        .getBytes(StandardCharsets.US_ASCII));
        assertThat(phone.getInputStream().read()).isEqualTo('H');
        return phone;
    }

    private static void readSlowly(Socket phone) {
        var part = new byte[2_000];
        try {
            InputStream answer = phone.getInputStream();
            while (answer.read(part) >= 0) {
                Thread.sleep(20);
            }
        } catch (IOException | InterruptedException e) {
            // The server has had enough.
        }
    }
}
