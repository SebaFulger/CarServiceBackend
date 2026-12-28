package com.carservice;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;
import org.junit.jupiter.api.Test;

/** What ships. Maven builds the jar right before the integration tests. */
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

    private static List<String> files() throws IOException {
        try (var built = Files.newDirectoryStream(Path.of("target"), "*.jar");
                var jar = new JarFile(built.iterator().next().toFile())) {
            return jar.stream().map(ZipEntry::getName).toList();
        }
    }
}
