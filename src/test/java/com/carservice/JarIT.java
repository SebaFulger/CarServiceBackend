package com.carservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeout;

import com.carservice.support.RunningJar;
import com.carservice.support.Session;
import com.carservice.support.SharedPostgres;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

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
