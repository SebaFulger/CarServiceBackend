package com.carservice.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.web.SentFile;
import com.carservice.feature.Feature;
import com.carservice.feature.FeatureSwitches;
import com.carservice.support.SentFiles;
import com.carservice.support.TestFiles;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.util.unit.DataSize;

class FileStorageTest {

    private static final UUID SHOP = UUID.randomUUID();
    private static final Instant DUE = Instant.parse("2026-12-29T13:00:00Z");
    private static final StorageProperties SETTINGS = ObjectStoreTest.settings("http://storage:7070", null);

    private final ObjectStore objects = mock();
    private final VirusScanner scanner = mock();
    private final ScheduledDeletions deletions = mock();
    private final FeatureSwitches switches = mock();
    private final SentFile photo = SentFiles.of("image/jpeg", TestFiles.jpeg());

    @BeforeEach
    void decideAboutTheScanner() {
        when(scanner.isConfigured()).thenReturn(true);
        when(switches.isOn(Feature.UPLOADS)).thenReturn(true);
        when(deletions.schedule(any(), any())).thenReturn(DUE);
    }

    /** In any other order something could be left behind, or stored without a scan. */
    @Test
    void scansThenPlansTheDeletionAndOnlyThenStores() throws Exception {
        StoredFile stored = storage(SETTINGS).store(SHOP, photo, FileType.JPEG);

        assertThat(stored.key()).isEqualTo(SHOP + "/" + stored.id());
        assertThat(stored.deletedAt()).isEqualTo(DUE);
        var order = inOrder(scanner, deletions, objects);
        order.verify(scanner).requireClean(photo);
        order.verify(deletions)
                .schedule(List.of(new DiscardedFile(stored.key(), SHOP, null, photo.size())), Duration.ofHours(1));
        order.verify(objects).put(eq(stored.key()), any(), eq(photo.size()), eq(FileType.JPEG));
    }

    /** What was sent has been scanned by then, and nothing but its pixels is in ours. */
    @Test
    void storesOurOwnFileWithoutAnotherScan() throws Exception {
        byte[] logo = TestFiles.png();

        StoredFile stored = storage(SETTINGS).storeOwn(SHOP, logo, FileType.PNG);

        verify(scanner, never()).requireClean(any());
        var order = inOrder(deletions, objects);
        order.verify(deletions)
                .schedule(List.of(new DiscardedFile(stored.key(), SHOP, null, logo.length)), Duration.ofHours(1));
        order.verify(objects).put(eq(stored.key()), any(), eq(logo.length), eq(FileType.PNG));
    }

    @Test
    void storesNothingThatTheScannerRefuses() {
        doThrow(new ApiException(ErrorCode.FILE_NOT_ACCEPTED)).when(scanner).requireClean(photo);

        assertRefused(ErrorCode.FILE_NOT_ACCEPTED, () -> storage(SETTINGS).store(SHOP, photo, FileType.JPEG));

        verifyNoInteractions(objects);
        verify(deletions, never()).schedule(any(), any());
    }

    /** What is deleted stays for a month, so somebody who uploads and deletes in a loop has to be stopped. */
    @Test
    void takesNothingMoreWhileTooMuchOfTheShopWaits() {
        long limit = SETTINGS.waitingPerShop().toBytes();
        when(deletions.sumWaiting(SHOP)).thenReturn(limit - photo.size() + 1);

        assertRefused(ErrorCode.STORAGE_FULL, () -> storage(SETTINGS).store(SHOP, photo, FileType.JPEG));
        verify(scanner, never()).requireClean(any());
        verifyNoInteractions(objects);

        when(deletions.sumWaiting(SHOP)).thenReturn(limit - photo.size());
        storage(SETTINGS).store(SHOP, photo, FileType.JPEG);
    }

    /** The deletion stays planned, because the storage may have it after all. */
    @Test
    void reportsAStorageThatFails() throws Exception {
        doThrow(new TimeoutException()).when(objects).put(anyString(), any(), anyInt(), any());

        assertRefused(ErrorCode.UPLOADS_UNAVAILABLE, () -> storage(SETTINGS).store(SHOP, photo, FileType.JPEG));

        verify(deletions).schedule(any(), any());
    }

    @Test
    void isClosedWithoutAStorageOrADecisionAboutTheScanner() {
        assertRefused(
                ErrorCode.UPLOADS_UNAVAILABLE,
                () -> storage(ObjectStoreTest.settings(null, null)).requireOpen());

        when(scanner.isConfigured()).thenReturn(false);
        assertRefused(ErrorCode.UPLOADS_UNAVAILABLE, () -> storage(SETTINGS).requireOpen());
        assertRefused(ErrorCode.UPLOADS_UNAVAILABLE, () -> storage(SETTINGS).store(SHOP, photo, FileType.JPEG));
        verifyNoInteractions(objects, deletions);
    }

    /** What is there can be opened all the same. */
    @Test
    void takesNothingWhileUploadsAreSwitchedOff() {
        when(switches.isOn(Feature.UPLOADS)).thenReturn(false);
        when(objects.addressOf("shop/file")).thenReturn("https://files.example/shop/file");

        assertThat(storage(SETTINGS).areOpen()).isFalse();
        assertRefused(ErrorCode.UPLOADS_UNAVAILABLE, () -> storage(SETTINGS).store(SHOP, photo, FileType.JPEG));
        assertThat(storage(SETTINGS).addressOf("shop/file")).isPresent();
    }

    @Test
    void savesNoRowForAFileThatIsBeingDeleted() {
        var stored = new StoredFile(UUID.randomUUID(), "shop/file", DUE);
        assertRefused(ErrorCode.UPLOADS_UNAVAILABLE, () -> storage(SETTINGS).keep(stored));

        when(deletions.cancel("shop/file", DUE)).thenReturn(true);
        storage(SETTINGS).keep(stored);
    }

    @Test
    void keepsADeletedFileAsLongAsABackup() {
        var file = new DiscardedFile("shop/file", SHOP, UUID.randomUUID(), 10);

        storage(SETTINGS).deleteLater(List.of(file));

        verify(deletions).schedule(List.of(file), Duration.ofDays(30));
    }

    @Test
    void hasNoAddressesWithoutAStorage() {
        when(objects.addressOf("shop/file")).thenReturn("https://files.example/shop/file");

        assertThat(storage(SETTINGS).addressOf("shop/file")).contains("https://files.example/shop/file");
        assertThat(storage(ObjectStoreTest.settings(null, null)).addressOf("shop/file"))
                .isEmpty();
    }

    /** Whatever goes wrong, the caller goes on without the file. */
    @Test
    void readsAFileOrNothing() throws Exception {
        when(objects.get("shop/logo", 1024, Duration.ofSeconds(2))).thenReturn(TestFiles.png());
        when(objects.get("shop/late", 1024, Duration.ofSeconds(2))).thenThrow(new TimeoutException());

        assertThat(read(SETTINGS, "shop/logo")).contains(TestFiles.png());
        assertThat(read(SETTINGS, "shop/late")).isEmpty();
        assertThat(read(ObjectStoreTest.settings(null, null), "shop/logo")).isEmpty();
    }

    private Optional<byte[]> read(StorageProperties settings, String key) {
        return storage(settings).read(key, DataSize.ofKilobytes(1), Duration.ofSeconds(2));
    }

    private FileStorage storage(StorageProperties settings) {
        return new FileStorage(objects, scanner, deletions, settings, switches);
    }

    private static void assertRefused(ErrorCode code, Executable call) {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(call::execute)
                .extracting(ApiException::code)
                .isEqualTo(code);
    }
}
