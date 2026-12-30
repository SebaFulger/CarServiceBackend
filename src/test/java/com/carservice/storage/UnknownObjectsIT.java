package com.carservice.storage;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.common.Ids;
import com.carservice.common.time.SqlTime;
import com.carservice.support.IntegrationTest;
import com.carservice.support.Session;
import com.carservice.support.TestShops;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** What restore.sh asks after a restore, with the keys of the database that it has replaced (ADR 0008). */
@IntegrationTest
class UnknownObjectsIT {

    private static final Duration AN_HOUR = Duration.ofHours(1);
    private static final Duration THIRTY_DAYS = Duration.ofDays(30);
    private static final int UPLOADS_AT_ONCE = 8;
    private static final Duration LONG_ENOUGH = Duration.ofSeconds(5);
    private static final Duration TOO_LONG = Duration.ofMinutes(2);

    @Autowired
    private ScheduledDeletions deletions;

    @Autowired
    private FileStorage files;

    @Autowired
    private TestShops shops;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private PlatformTransactionManager transactions;

    private Session owner;
    private UUID car;

    @BeforeEach
    void openAShop() {
        owner = shops.registerOwner();
        car = shops.addVehicle(owner);
    }

    @Test
    void schedulesOnlyWhatNothingKnows() {
        Instant due = Instant.parse("2027-01-29T12:00:00Z");
        String kept = FileStorage.keyOf(owner.shopId(), shops.addFile(owner, car));
        String logo = newKey();
        jdbc.sql("UPDATE shops SET logo_key = ? WHERE id = ?")
                .params(logo, owner.shopId())
                .update();
        String waiting = newKey();
        Instant deletedAt = deletions.schedule(List.of(discarded(waiting)), AN_HOUR);
        String uploadedAfterTheBackup = newKey();
        String ofAShopThatIsGone = UUID.randomUUID() + "/" + UUID.randomUUID();
        List<String> all =
                List.of(kept, logo, waiting, uploadedAfterTheBackup, ofAShopThatIsGone, uploadedAfterTheBackup);

        assertThat(scheduleUnknown(all, due)).isEqualTo(2);
        assertThat(scheduleUnknown(all, due.plusSeconds(60))).isZero();

        assertThat(dueOf(kept)).isEmpty();
        assertThat(dueOf(logo)).isEmpty();
        assertThat(dueOf(waiting)).containsExactly(deletedAt);
        assertThat(dueOf(uploadedAfterTheBackup)).containsExactly(due);
        assertThat(dueOf(ofAShopThatIsGone)).containsExactly(due);
    }

    /** An upload swaps one row for another. A question that looked at them one after the other could miss both. */
    @Test
    void neverSchedulesAFileThatIsBeingSaved() throws Exception {
        Set<String> bucket = ConcurrentHashMap.newKeySet();
        Set<String> saved = ConcurrentHashMap.newKeySet();
        var over = new AtomicBoolean();
        int questions = 0;
        try (var threads = Executors.newFixedThreadPool(UPLOADS_AT_ONCE)) {
            List<Future<?>> uploads = new ArrayList<>();
            for (int i = 0; i < UPLOADS_AT_ONCE; i++) {
                uploads.add(threads.submit(() -> {
                    while (!over.get()) {
                        saved.add(upload(bucket));
                    }
                }));
            }
            long start = System.nanoTime();
            try {
                // A slow machine takes longer for as many tries. If it never gets there, the numbers below say so.
                while (System.nanoTime() - start < LONG_ENOUGH.toNanos()
                        || (questions <= 10 || saved.size() <= 1000)
                                && System.nanoTime() - start < TOO_LONG.toNanos()) {
                    scheduleUnknown(List.copyOf(bucket), Instant.now().plus(THIRTY_DAYS));
                    questions++;
                }
            } finally {
                over.set(true);
            }
            for (Future<?> upload : uploads) {
                upload.get();
            }
        }

        assertThat(questions).isGreaterThan(10);
        assertThat(saved).hasSizeGreaterThan(1000);
        assertThat(jdbc.sql("SELECT object_key FROM stored_object_deletions WHERE shop_id = ?")
                        .param(owner.shopId())
                        .query(String.class)
                        .list())
                .isEmpty();
    }

    /** The steps of a real one, without the file: the bucket has it only after its deletion is scheduled. */
    private String upload(Set<String> bucket) {
        UUID id = Ids.next();
        String key = FileStorage.keyOf(owner.shopId(), id);
        Instant due = deletions.schedule(List.of(discarded(key)), AN_HOUR);
        bucket.add(key);
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            jdbc.sql("""
                            INSERT INTO attachments (id, shop_id, vehicle_id, kind, file_name, content_type, size_bytes,
                                                     uploaded_by, created_at)
                            VALUES (?, ?, ?, 'OTHER', 'x', 'image/png', 1, ?, now())""").params(id, owner.shopId(), car, owner.userId()).update();
            files.keep(new StoredFile(id, key, due));
        });
        return key;
    }

    private long scheduleUnknown(Collection<String> keys, Instant due) {
        return jdbc.sql("SELECT schedule_unknown_objects(CAST(? AS text[]), ?)")
                .params(keys.toArray(String[]::new), SqlTime.utc(due))
                .query(Long.class)
                .single();
    }

    private List<Instant> dueOf(String key) {
        return jdbc.sql("SELECT due_at FROM stored_object_deletions WHERE object_key = ?")
                .param(key)
                .query((row, number) ->
                        row.getObject("due_at", OffsetDateTime.class).toInstant())
                .list();
    }

    private String newKey() {
        return FileStorage.keyOf(owner.shopId(), UUID.randomUUID());
    }

    private DiscardedFile discarded(String key) {
        return new DiscardedFile(key, owner.shopId(), null, 1);
    }
}
