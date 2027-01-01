package com.carservice.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.carservice.support.FakeClamd;
import com.carservice.support.RunningJar;
import com.carservice.support.Session;
import com.carservice.support.SharedPostgres;
import com.carservice.support.SharedStorage;
import com.carservice.support.TestFiles;
import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;

/** With the jar and the variables of a server. */
class KilledUploadIT {

    private static final Duration PATIENCE = Duration.ofSeconds(20);

    @Test
    void leavesNoFileBehindWhenTheApiIsKilledBetweenStoringAndSaving() throws Exception {
        DataSource database = SharedPostgres.createDatabase("killed_upload");
        try (var clamd = new FakeClamd()) {
            Map<String, String> variables = variables(database.getConnection(), clamd);
            Session owner;
            UUID kept;
            try (var jar = new RunningJar("not_used_by_the_first", variables);
                    Connection other = database.getConnection()) {
                owner = jar.shops().registerOwner();
                UUID car = jar.shops().addVehicle(owner);
                kept = jar.shops().addFile(owner, car);
                lock(other, car);
                Session caller = owner;
                Thread upload = Thread.ofVirtual().start(() -> sendAPhoto(jar, caller, car));
                await().atMost(PATIENCE)
                        .until(() -> SharedStorage.objectsOf(caller.shopId()).size() == 2);

                jar.kill();
                upload.join(PATIENCE);
            }
            assertThat(SharedStorage.objectsOf(owner.shopId())).hasSize(2);

            variables.put("APP_STORAGE_CLEANUPCRON", "* * * * * *");
            try (var next = new RunningJar("not_used_by_the_second", variables)) {
                await().atMost(PATIENCE)
                        .until(() -> SharedStorage.objectsOf(owner.shopId()).size() == 1);
                assertThat(SharedStorage.objectsOf(owner.shopId())).containsExactly(owner.shopId() + "/" + kept);
                assertThat(next.api()
                                .get("/shop")
                                .as(next.shops().signIn(owner.email(), owner.password()))
                                .send()
                                .status())
                        .isEqualTo(200);
            }
        }
    }

    private static Map<String, String> variables(Connection connection, FakeClamd clamd) throws SQLException {
        try (connection) {
            Map<String, String> variables = new HashMap<>(Map.of(
                    "SPRING_DATASOURCE_URL", connection.getMetaData().getURL(),
                    "APP_STORAGE_UNSAVEDAFTER", "1s",
                    "APP_STORAGE_CLEANUPCRON", "-",
                    "APP_SCANNER", "clamav",
                    "APP_SCANNER_HOST", "localhost",
                    "APP_SCANNER_PORT", String.valueOf(clamd.port())));
            SharedStorage.settings()
                    .forEach((name, value) ->
                            variables.put("APP_STORAGE_" + name.toUpperCase().replace('-', '_'), value));
            return variables;
        }
    }

    /** The upload needs this row for its last step, and waits for it. */
    private static void lock(Connection other, UUID car) throws SQLException {
        other.setAutoCommit(false);
        try (var statement = other.prepareStatement("SELECT id FROM vehicles WHERE id = ? FOR UPDATE")) {
            statement.setObject(1, car);
            statement.execute();
        }
    }

    /** Never gets an answer. */
    private static void sendAPhoto(RunningJar jar, Session caller, UUID car) {
        try {
            jar.api()
                    .post("/uploads/attachments?fileName=a.jpg&vehicleId=" + car)
                    .as(caller)
                    .file("image/jpeg", TestFiles.jpeg())
                    .send();
        } catch (RuntimeException e) {
            assertThat(e).hasRootCauseInstanceOf(IOException.class);
        }
    }
}
