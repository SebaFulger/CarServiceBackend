package com.carservice.support;

import static org.awaitility.Awaitility.await;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.TestSocketUtils;

/** The jar that ships, in a process and with a database of its own, configured only by variables as in the image. */
public final class RunningJar implements AutoCloseable {

    private final int port = findPort();
    private final int managementPort = findPort();
    private final ApiClient api = new ApiClient(() -> port, () -> managementPort);
    private final MailServer mailServer = new MailServer();
    private final DriverManagerDataSource database;
    private final Path output;
    private final Process process;

    /** @param name of the new database */
    public RunningJar(String name, Map<String, String> variables) throws IOException {
        database = SharedPostgres.createDatabase(name);
        output = Files.createTempFile(name, ".log");
        var command = new ProcessBuilder(System.getProperty("java.home") + "/bin/java", "-jar", file().getPath())
                .redirectErrorStream(true)
                .redirectOutput(output.toFile());
        // Nothing from the machine that runs the test.
        command.environment().clear();
        command.environment()
                .putAll(Map.of(
                        "SERVER_PORT", String.valueOf(port),
                        "MANAGEMENT_SERVER_PORT", String.valueOf(managementPort),
                        "SPRING_DATASOURCE_URL", database.getUrl(),
                        "SPRING_DATASOURCE_USERNAME", database.getUsername(),
                        "SPRING_DATASOURCE_PASSWORD", database.getPassword(),
                        "APP_JWT_KEYS_0_ID", "test",
                        "APP_JWT_KEYS_0_SECRET", "${random.value}${random.value}",
                        "APP_BREACHEDPASSWORDS_ENABLED", "false"));
        // The mail server of the tests knows neither TLS nor passwords.
        command.environment()
                .putAll(Map.of(
                        "SPRING_MAIL_HOST", "localhost",
                        "SPRING_MAIL_PORT", String.valueOf(mailServer.port()),
                        "APP_MAIL_SECURE", "false",
                        "APP_MAIL_FROM", "CarService <no-reply@carservice.test>",
                        "APP_MAIL_SUPPORT", "ajutor@carservice.test",
                        "APP_MAIL_SENDCRON", "* * * * * *",
                        "APP_SITE_URL", "https://carservice.test"));
        command.environment().putAll(variables);
        process = command.start();
        try {
            await().atMost(Duration.ofMinutes(1))
                    .ignoreExceptions()
                    .failFast("The jar stopped", () -> !process.isAlive())
                    .until(() -> api.atTheManagementPort("GET", "/actuator/health/readiness")
                                    .send()
                                    .status()
                            == 200);
        } catch (RuntimeException e) {
            close();
            throw new IllegalStateException(Files.readString(output), e);
        }
    }

    /**
     * Below those that the system hands out by itself, on macOS and on Linux. One of these can be taken by any connection
     * in the seconds until the jar listens.
     */
    private static int findPort() {
        return IntStream.generate(TestSocketUtils::findAvailableTcpPort)
                .filter(found -> found >= 20_000 && found < 32_768)
                .findFirst()
                .orElseThrow();
    }

    /** Built by Maven right before the integration tests. */
    public static File file() throws IOException {
        try (var built = Files.newDirectoryStream(Path.of("target"), "*.jar")) {
            return built.iterator().next().toFile();
        }
    }

    public int port() {
        return port;
    }

    public ApiClient api() {
        return api;
    }

    public TestShops shops() {
        return new TestShops(api, new Mailbox(mailServer, () -> {}));
    }

    public MailServer mailServer() {
        return mailServer;
    }

    public JdbcClient jdbc() {
        return JdbcClient.create(database);
    }

    /** Stops the jar and returns every line it wrote to either stream, which Docker does not keep apart. */
    public List<String> log() throws IOException {
        close();
        return Files.readAllLines(output);
    }

    /** Like a machine that loses power: nothing can be finished. */
    public void kill() throws InterruptedException {
        process.destroyForcibly().waitFor();
    }

    @Override
    public void close() {
        process.destroy();
        mailServer.close();
        try {
            if (!process.waitFor(30, TimeUnit.SECONDS)) {
                process.destroyForcibly();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
