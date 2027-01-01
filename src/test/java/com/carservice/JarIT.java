package com.carservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeout;

import com.carservice.support.RunningJar;
import com.carservice.support.Session;
import com.carservice.support.SharedPostgres;
import com.carservice.support.TestFiles;
import com.carservice.support.TestShops;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/** What ships, and what only shows when it runs by itself. */
class JarIT {

    /** It waits 30 seconds, as long as the connection pool does unless told otherwise. We say 5. */
    private static final Duration WELL_BEFORE_NGINX_GIVES_UP = Duration.ofSeconds(20);

    @Test
    void leavesSwaggerUiOut() throws IOException {
        assertThat(files())
                .anyMatch(name -> name.startsWith("BOOT-INF/lib/spring-webmvc"))
                .noneMatch(name -> name.contains("springdoc") || name.contains("swagger"));
    }

    @Test
    void leavesTheDemoAccountsAndTheLocalProfileOut() throws IOException {
        assertThat(files())
                .contains(
                        "BOOT-INF/classes/application.yml",
                        "BOOT-INF/classes/db/migration/V1__shops_users_and_sessions.sql")
                .noneMatch(name -> name.contains("demo") || name.contains("application-"));
    }

    /** Anyone can read their password in the repository. */
    @Test
    void refusesToStartOnADatabaseThatHasTheDemoAccounts() {
        var demo = SharedPostgres.createDatabase("demo_accounts");
        Flyway.configure()
                .dataSource(demo)
                .locations("classpath:db/migration", "classpath:db/demo")
                .load()
                .migrate();

        assertThatThrownBy(() -> new RunningJar("not_used", Map.of("SPRING_DATASOURCE_URL", demo.getUrl())).close())
                .hasMessageContaining("applied migration not resolved locally: demo data");
    }

    @Test
    void refusesToStartWithoutAMailServer() {
        assertThatThrownBy(() -> new RunningJar("no_mail", Map.of("SPRING_MAIL_HOST", "")).close())
                .hasMessageContaining("Set SPRING_MAIL_HOST");
    }

    @Test
    void worksWithoutAStorageAndRefusesUploads() throws IOException {
        try (var jar = new RunningJar("no_storage", Map.of())) {
            Session owner = jar.shops().registerOwner();
            UUID car = jar.shops().addVehicle(owner);

            jar.api()
                    .post("/uploads/attachments?fileName=a.jpg&vehicleId=" + car)
                    .as(owner)
                    .file("image/jpeg", TestFiles.jpeg())
                    .send()
                    .expectError(503, "UPLOADS_UNAVAILABLE");

            jar.api().get("/attachments?vehicleId=" + car).as(owner).send().expect(200);
            assertThat(jar.log()).anyMatch(line -> line.contains("Uploads are off"));
        }
    }

    @Test
    void signsInSomeoneFromBeforePhase3WithTheirPassword() throws IOException {
        var phase2 = SharedPostgres.createDatabase("phase_2");
        Flyway.configure()
                .dataSource(phase2)
                .locations("classpath:db/migration")
                .target("2")
                .load()
                .migrate();
        JdbcClient.create(phase2).sql("""
                INSERT INTO shops (id, name, currency, time_zone, status, version, created_at, updated_at)
                VALUES ('01930000-0000-7000-8000-000000000009', 'Atelier Vechi', 'RON', 'Europe/Bucharest', 'ACTIVE', 4,
                        now(), now());
                INSERT INTO users (id, shop_id, email, full_name, password_hash, role, active, version, created_at,
                                   updated_at)
                VALUES ('01930000-0000-7000-8000-000000000909', '01930000-0000-7000-8000-000000000009', 'vechi@shop.test',
                        'Ana Pop', '{bcrypt}$2a$10$x5A8k/Et.wDn4KEyodK/Huqe26ivzrzurZUVgwN7KVyNCaGjEowfq', 'OWNER', true, 2,
                        now(), now())""").update();

        try (var jar = new RunningJar("not_used_either", Map.of("SPRING_DATASOURCE_URL", phase2.getUrl()))) {
            Session owner = jar.shops().signIn("vechi@shop.test", TestShops.PASSWORD);

            JsonNode shop = jar.api().get("/shop").as(owner).send().expect(200).json();
            assertThat(shop.get("name").stringValue()).isEqualTo("Atelier Vechi");
            assertThat(shop.get("language").stringValue()).isEqualTo("RO");
            jar.shops().addColleague(owner, "MECHANIC");
        }
    }

    /** A restart would not bring the database back, so only readiness may change. */
    @Test
    void isNotReadyWithoutItsDatabaseButStaysAlive() throws IOException {
        try (var jar = new RunningJar("gone", Map.of())) {
            Session owner = jar.shops().registerOwner();
            SharedPostgres.dropDatabase("gone");

            assertTimeout(
                    WELL_BEFORE_NGINX_GIVES_UP,
                    () -> assertThat(health(jar, "readiness", 503)).isEqualTo("{\"status\":\"DOWN\"}"));
            assertTimeout(
                    WELL_BEFORE_NGINX_GIVES_UP,
                    () -> jar.api().get("/shop").as(owner).send().expectError(500, "INTERNAL_ERROR"));
            assertThat(health(jar, "liveness", 200)).isEqualTo("{\"status\":\"UP\"}");
        }
    }

    private static String health(RunningJar jar, String probe, int expectedStatus) {
        return jar.api()
                .atTheManagementPort("GET", "/actuator/health/" + probe)
                .send()
                .expect(expectedStatus)
                .text();
    }

    private static List<String> files() throws IOException {
        try (var jar = new JarFile(RunningJar.file())) {
            return jar.stream().map(ZipEntry::getName).toList();
        }
    }
}
