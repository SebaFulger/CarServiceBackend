package com.carservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.support.RunningJar;
import com.carservice.support.SharedPostgres;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;
import org.junit.jupiter.api.Test;

/** What ships, and what only shows when it runs by itself. */
class JarIT {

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

    /** A restart would not bring the database back, so only readiness may change. */
    @Test
    void isNotReadyWithoutItsDatabaseButStaysAlive() throws IOException {
        try (var jar = new RunningJar("gone", Map.of("SPRING_DATASOURCE_HIKARI_CONNECTIONTIMEOUT", "1000"))) {
            SharedPostgres.dropDatabase("gone");

            assertThat(health(jar, "readiness", 503)).isEqualTo("{\"status\":\"DOWN\"}");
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
