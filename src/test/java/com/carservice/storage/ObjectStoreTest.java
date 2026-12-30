package com.carservice.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.carservice.support.SilentServer;
import com.carservice.support.TestFiles;
import java.io.ByteArrayInputStream;
import java.time.Duration;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

/** What needs no storage. AttachmentIT and DeletionJobIT have the rest. */
class ObjectStoreTest {

    /** More than a connection holds while nobody reads, so the sender is stuck in the middle of the file. */
    private static final int LARGE = 8 * 1024 * 1024;

    @Test
    void doesNotWaitForAStorageThatHangs() {
        try (var hanging = new SilentServer()) {
            ObjectStore store = storeAt("http://localhost:" + hanging.port(), null);

            assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
                assertThatExceptionOfType(TimeoutException.class)
                        .isThrownBy(() -> store.put(
                                "shop/file",
                                () -> new ByteArrayInputStream(TestFiles.jpegOf(LARGE)),
                                LARGE,
                                FileType.JPEG));
                assertThatExceptionOfType(TimeoutException.class).isThrownBy(() -> store.delete("shop/file"));
                assertThatExceptionOfType(TimeoutException.class)
                        .isThrownBy(() -> store.get("shop/file", LARGE, Duration.ofMillis(100)));
            });
        }
    }

    @Test
    void signsForTheAddressThatABrowserUses() {
        assertThat(storeAt("http://storage:7070", "https://files.example").addressOf("shop/file"))
                .startsWith("https://files.example/files/shop/file?")
                .contains("X-Amz-Expires=300")
                .doesNotContain("a-secret");
        assertThat(storeAt("http://storage:7070", null).addressOf("shop/file"))
                .startsWith("http://storage:7070/files/shop/file?");
    }

    static StorageProperties settings(String endpoint, String publicEndpoint) {
        return new StorageProperties(
                endpoint,
                publicEndpoint,
                "us-east-1",
                "files",
                "someone",
                "a-secret",
                Duration.ofSeconds(1),
                Duration.ofMinutes(5),
                Duration.ofHours(1),
                Duration.ofDays(30),
                DataSize.ofGigabytes(10));
    }

    private static ObjectStore storeAt(String endpoint, String publicEndpoint) {
        return new ObjectStore(settings(endpoint, publicEndpoint));
    }
}
