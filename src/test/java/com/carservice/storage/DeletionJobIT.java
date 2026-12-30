package com.carservice.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.awaitility.Awaitility.await;

import com.carservice.common.error.ApiException;
import com.carservice.common.web.SentFile;
import com.carservice.support.Download;
import com.carservice.support.IntegrationTest;
import com.carservice.support.SentFiles;
import com.carservice.support.Session;
import com.carservice.support.SharedStorage;
import com.carservice.support.TestClock;
import com.carservice.support.TestFiles;
import com.carservice.support.TestShops;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Nothing is left behind, and nothing goes that is in use, whoever comes first. */
@IntegrationTest
class DeletionJobIT {

    private static final Duration AN_HOUR = Duration.ofHours(1);

    @Autowired
    private FileStorage files;

    @Autowired
    private ScheduledDeletions deletions;

    @Autowired
    private DeletionJob job;

    @Autowired
    private StorageProperties settings;

    @Autowired
    private TestShops shops;

    @Autowired
    private TestClock clock;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private PlatformTransactionManager transactions;

    private final UUID shop = UUID.randomUUID();

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @Test
    void deletesWhatNobodySavedAfterAnHourAndNotBefore() {
        StoredFile unsaved = store();

        clock.advance(AN_HOUR.minusSeconds(5));
        job.deleteDue();
        assertThat(SharedStorage.objectsOf(shop)).containsExactly(unsaved.key());

        clock.advance(Duration.ofSeconds(10));
        job.deleteDue();
        assertThat(SharedStorage.objectsOf(shop)).isEmpty();
    }

    @Test
    void neverDeletesWhatIsInUse() {
        Session owner = shops.registerOwner();
        UUID car = shops.addVehicle(owner);
        shops.addFile(owner, car);

        clock.advance(Duration.ofDays(400));
        job.deleteDue();

        assertThat(SharedStorage.objectsOf(owner.shopId())).hasSize(1);
    }

    @Test
    void deletesADeletedFileAfterThirtyDays() {
        StoredFile file = store();
        transaction().executeWithoutResult(status -> files.keep(file));
        transaction().executeWithoutResult(status -> files.deleteLater(List.of(discarded(file.key()))));

        clock.advance(Duration.ofDays(30).minusSeconds(5));
        job.deleteDue();
        assertThat(SharedStorage.objectsOf(shop)).hasSize(1);

        clock.advance(Duration.ofSeconds(10));
        job.deleteDue();
        assertThat(SharedStorage.objectsOf(shop)).isEmpty();
    }

    /** The one statement on a table of shops, so nobody else adds the shop to it. */
    @Test
    void deletesTheFilesOfAVehicleOnlyInItsOwnShop() {
        Session owner = shops.registerOwner();
        UUID car = shops.addVehicle(owner);
        UUID othersCar = shops.addVehicle(owner);
        UUID file = shops.addFile(owner, car);
        shops.addFile(owner, othersCar);

        transaction().executeWithoutResult(status -> files.deleteAllOfVehicleLater(shop, car));
        assertThat(attachmentsOf(owner)).isEqualTo(2);

        transaction().executeWithoutResult(status -> files.deleteAllOfVehicleLater(owner.shopId(), car));
        assertThat(attachmentsOf(owner)).isOne();
        clock.advance(Duration.ofDays(30).plusSeconds(1));
        job.deleteDue();
        assertThat(SharedStorage.objectsOf(owner.shopId()))
                .hasSize(1)
                .doesNotContain(FileStorage.keyOf(owner.shopId(), file));
    }

    private long attachmentsOf(Session owner) {
        return jdbc.sql("SELECT count(*) FROM attachments WHERE shop_id = ?")
                .param(owner.shopId())
                .query(Long.class)
                .single();
    }

    /** From here on the object can disappear at any moment, so no row may name it. */
    @Test
    void doesNotKeepAFileThatTheJobHasTaken() {
        StoredFile file = store();
        clock.advance(AN_HOUR.plusSeconds(1));
        assertThat(deletions.takeDue()).contains(file.key());

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> transaction().executeWithoutResult(status -> files.keep(file)));
        // Not even for an instance whose clock is behind.
        clock.reset();
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> transaction().executeWithoutResult(status -> files.keep(file)));
    }

    @Test
    void doesNotTakeAFileThatIsBeingSaved() throws Exception {
        StoredFile file = store();
        clock.advance(AN_HOUR.plusSeconds(1));

        transaction().executeWithoutResult(status -> {
            files.keep(file);
            assertThat(inAnotherThread(deletions::takeDue)).doesNotContain(file.key());
        });

        assertThat(deletions.takeDue()).doesNotContain(file.key());
        assertThat(SharedStorage.objectsOf(shop)).hasSize(1);
    }

    @Test
    void sharesTheWorkBetweenTwoInstances() throws Exception {
        Set<String> scheduled = new HashSet<>();
        for (int i = 0; i < 300; i++) {
            scheduled.add(shop + "/" + i);
        }
        deletions.schedule(scheduled.stream().map(this::discarded).toList(), Duration.ofSeconds(-1));
        var ready = new CountDownLatch(4);
        List<String> taken = new ArrayList<>();

        try (var instances = Executors.newFixedThreadPool(4)) {
            List<Future<List<String>>> all = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                all.add(instances.submit(() -> {
                    ready.countDown();
                    ready.await();
                    return deletions.takeDue();
                }));
            }
            for (Future<List<String>> each : all) {
                taken.addAll(each.get());
            }
        }

        assertThat(taken).doesNotHaveDuplicates();
        taken.addAll(deletions.takeDue());
        assertThat(taken).doesNotHaveDuplicates().containsAll(scheduled);
        scheduled.forEach(deletions::close);
    }

    /** Whether a storage that hangs has deleted something shows only later, so it is asked again. */
    @Test
    void triesAgainWhenTheStorageIsBack() {
        StoredFile file = store();
        clock.advance(AN_HOUR.plusSeconds(1));
        SharedStorage.whileSilent(job::deleteDue);
        assertThat(isScheduled(file)).isTrue();

        job.deleteDue();
        assertThat(isScheduled(file)).isTrue();

        clock.advance(Duration.ofMinutes(10));
        job.deleteDue();
        assertThat(isScheduled(file)).isFalse();
        assertThat(SharedStorage.objectsOf(shop)).isEmpty();
    }

    /** The storage keeps its own time, so only this can show it. Five minutes are in the address, see ObjectStoreTest. */
    @Test
    void closesAnAddressWhenItsTimeIsOver() {
        String key = store().key();
        var brief = new StorageProperties(
                settings.endpoint(),
                null,
                settings.region(),
                settings.bucket(),
                settings.accessKey(),
                settings.secretKey(),
                settings.timeout(),
                Duration.ofSeconds(2),
                AN_HOUR,
                AN_HOUR,
                settings.waitingPerShop());
        String address = new ObjectStore(brief).addressOf(key);

        assertThat(Download.from(address).status()).isEqualTo(200);
        await().atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> assertThat(Download.from(address).status()).isEqualTo(403));
    }

    private boolean isScheduled(StoredFile file) {
        return jdbc.sql("SELECT count(*) = 1 FROM stored_object_deletions WHERE object_key = ?")
                .param(file.key())
                .query(Boolean.class)
                .single();
    }

    private DiscardedFile discarded(String key) {
        return new DiscardedFile(key, shop, null, 1);
    }

    private StoredFile store() {
        SentFile photo = SentFiles.of("image/jpeg", TestFiles.jpeg());
        return files.store(shop, photo, FileType.JPEG);
    }

    private TransactionTemplate transaction() {
        return new TransactionTemplate(transactions);
    }

    private static List<String> inAnotherThread(Callable<List<String>> work) {
        try (var thread = Executors.newSingleThreadExecutor()) {
            return thread.submit(work).get();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
