package com.carservice.storage;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.storage.ScannerProperties.Scanner;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.ContextConsumer;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.SystemEnvironmentPropertySource;

/** With the names that a server uses, on top of application.yml. */
class StorageSettingsTest {

    private static final Map<String, Object> STORAGE = Map.of(
            "APP_STORAGE_ENDPOINT", "https://storage.example",
            "APP_STORAGE_REGION", "eu-central-1",
            "APP_STORAGE_BUCKET", "files",
            "APP_STORAGE_ACCESS_KEY", "someone",
            "APP_STORAGE_SECRET_KEY", "a-secret");

    @EnableConfigurationProperties({StorageProperties.class, ScannerProperties.class})
    @Configuration(proxyBeanMethods = false)
    static class Settings {}

    @Test
    void startsWithoutAStorage() {
        start(Map.of(), context -> {
            assertThat(context.getBean(StorageProperties.class).isConfigured()).isFalse();
            assertThat(context.getBean(ScannerProperties.class).scanner()).isNull();
        });
        start(Map.of("APP_STORAGE_ENDPOINT", "", "APP_SCANNER", "", "APP_SCANNER_HOST", ""), context -> {
            assertThat(context.getBean(StorageProperties.class).isConfigured()).isFalse();
            assertThat(context.getBean(ScannerProperties.class).scanner()).isNull();
        });
    }

    @Test
    void readsTheNamesOfTheRunbook() {
        start(with(STORAGE, "APP_SCANNER", "clamav", "APP_SCANNER_HOST", "clamd"), context -> {
            var storage = context.getBean(StorageProperties.class);
            assertThat(storage.isConfigured()).isTrue();
            assertThat(storage.accessKey()).isEqualTo("someone");
            assertThat(storage.endpointForBrowsers()).hasToString("https://storage.example");
            assertThat(storage.toString()).doesNotContain("a-secret", "someone");
            var scanner = context.getBean(ScannerProperties.class);
            assertThat(scanner.scanner()).isEqualTo(Scanner.CLAMAV);
            assertThat(scanner.scannerHost()).isEqualTo("clamd");
            assertThat(scanner.scannerPort()).isEqualTo(3310);
        });
        start(with(STORAGE, "APP_STORAGE_PUBLIC_ENDPOINT", "http://localhost:8470", "APP_SCANNER", "none"), context -> {
            assertThat(context.getBean(StorageProperties.class).endpointForBrowsers())
                    .hasToString("http://localhost:8470");
            assertThat(context.getBean(ScannerProperties.class).scanner()).isEqualTo(Scanner.NONE);
        });
    }

    /** Half a storage is a mistake, and nobody would notice it before the first photo. */
    @Test
    void refusesToStartWithHalfAStorageAndDoesNotPrintIt() {
        assertRefused(with(STORAGE, "APP_STORAGE_BUCKET", ""), "Set all of APP_STORAGE_ENDPOINT");
        assertRefused(Map.of("APP_STORAGE_SECRET_KEY", "a-secret"), "Set all of APP_STORAGE_ENDPOINT");
    }

    @Test
    void refusesToStartWithAScannerItCannotUse() {
        assertRefused(Map.of("APP_SCANNER", "clamav"), "Set APP_SCANNER_HOST");
        assertRefused(Map.of("APP_SCANNER", "yes"), "yes");
        assertRefused(Map.of("APP_SCANNER_HOST", "clamd", "APP_SCANNER", "clam"), "clam");
    }

    @Test
    void takesAHostWithoutAScannerForUndecided() {
        start(
                Map.of("APP_SCANNER_HOST", "clamd"),
                context -> assertThat(context.getBean(ScannerProperties.class).scanner())
                        .isNull());
    }

    private static void assertRefused(Map<String, Object> environment, String reason) {
        start(
                environment,
                context -> assertThat(context)
                        .hasFailed()
                        .getFailure()
                        .rootCause()
                        .message()
                        .contains(reason)
                        .doesNotContain("a-secret"));
    }

    private static Map<String, Object> with(Map<String, Object> environment, String... more) {
        Map<String, Object> changed = new HashMap<>(environment);
        for (int i = 0; i < more.length; i += 2) {
            changed.put(more[i], more[i + 1]);
        }
        return changed;
    }

    private static void start(Map<String, Object> environment, ContextConsumer<AssertableApplicationContext> check) {
        new ApplicationContextRunner()
                .withInitializer(context -> context.getEnvironment()
                        .getPropertySources()
                        .replace(
                                "systemEnvironment",
                                new SystemEnvironmentPropertySource("systemEnvironment", environment)))
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withUserConfiguration(Settings.class)
                .run(check);
    }
}
