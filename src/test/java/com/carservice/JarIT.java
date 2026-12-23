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
        assertThat(libraries())
                .anyMatch(name -> name.contains("spring-webmvc"))
                .noneMatch(name -> name.contains("springdoc") || name.contains("swagger"));
    }

    private static List<String> libraries() throws IOException {
        try (var built = Files.newDirectoryStream(Path.of("target"), "*.jar");
                var jar = new JarFile(built.iterator().next().toFile())) {
            return jar.stream()
                    .map(ZipEntry::getName)
                    .filter(name -> name.startsWith("BOOT-INF/lib/"))
                    .toList();
        }
    }
}
