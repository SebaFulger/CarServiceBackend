package com.carservice.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

/** The PostgreSQL server that all integration tests of a run share. Testcontainers removes it afterwards. */
public final class SharedPostgres {

    static final PostgreSQLContainer SERVER = new PostgreSQLContainer("postgres:16-alpine");

    static {
        SERVER.start();
    }

    private SharedPostgres() {}

    /** A database of its own, for a test that changes the schema. */
    public static DriverManagerDataSource createDatabase(String name) {
        server().sql("CREATE DATABASE " + name).update();
        String url = SERVER.getJdbcUrl().replace("/" + SERVER.getDatabaseName(), "/" + name);
        return new DriverManagerDataSource(url, SERVER.getUsername(), SERVER.getPassword());
    }

    /** Also cuts the connections it still has. */
    public static void dropDatabase(String name) {
        server().sql("DROP DATABASE " + name + " WITH (FORCE)").update();
    }

    /** All rows of the database that the running application uses, as a backup has them. */
    public static String dump() {
        return run("pg_dump", "--username", SERVER.getUsername(), "--data-only", SERVER.getDatabaseName());
    }

    /** Makes a backup of a database and restores it under another name, whoever works with the first one meanwhile. */
    public static DriverManagerDataSource restoreBackupOf(String name, String restored) {
        DriverManagerDataSource database = createDatabase(restored);
        run(
                "sh",
                "-c",
                "pg_dump --username %1$s --format custom %2$s | pg_restore --username %1$s --exit-on-error --dbname %3$s"
                        .formatted(SERVER.getUsername(), name, restored));
        return database;
    }

    /** Runs a file with psql, as somebody on a server would. Each setting is a name and its value, such as shops=5. */
    public static String runFile(String database, Path file, String... settings) {
        String inside = "/tmp/" + file.getFileName();
        SERVER.copyFileToContainer(MountableFile.forHostPath(file), inside);
        List<String> command = new ArrayList<>(List.of(
                "psql",
                "--username",
                SERVER.getUsername(),
                "--dbname",
                database,
                "--quiet",
                "--set",
                "ON_ERROR_STOP=1"));
        for (String setting : settings) {
            command.addAll(List.of("--set", setting));
        }
        command.addAll(List.of("--file", inside));
        return run(command.toArray(String[]::new));
    }

    private static String run(String... command) {
        try {
            var result = SERVER.execInContainer(command);
            if (result.getExitCode() != 0) {
                throw new IllegalStateException(result.getStderr());
            }
            return result.getStdout();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static JdbcClient server() {
        return JdbcClient.create(
                new DriverManagerDataSource(SERVER.getJdbcUrl(), SERVER.getUsername(), SERVER.getPassword()));
    }
}
