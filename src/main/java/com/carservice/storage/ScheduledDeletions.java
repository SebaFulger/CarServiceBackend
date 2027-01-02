package com.carservice.storage;

import com.carservice.common.time.SqlTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The objects that have to go, and when. Belongs to no shop, because the shop may be gone by then. An erasure makes what
 * waits due at once, inside the database.
 *
 * <p>Also deletes the rows of files when their vehicle or job goes. That is a table of shops, so the shop is in the
 * condition. Any number of rows becomes deletions in one statement, so none is lost in between and none is loaded.
 */
@Component
class ScheduledDeletions {

    private static final Duration NEXT_TRY = Duration.ofMinutes(10);

    private final JdbcClient jdbc;
    private final Clock clock;

    ScheduledDeletions(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * Takes part in the transaction of the caller, if there is one.
     *
     * @return when they are due, which {@link #cancel} asks for
     */
    @Transactional
    public Instant schedule(Collection<DiscardedFile> files, Duration after) {
        Instant due = clock.instant().plus(after);
        jdbc.sql("""
                        INSERT INTO stored_object_deletions (object_key, due_at, shop_id, vehicle_id, size_bytes)
                        SELECT object_key, :due, shop_id, vehicle_id, size_bytes
                          FROM unnest(CAST(:keys AS varchar[]), CAST(:shops AS uuid[]), CAST(:vehicles AS uuid[]),
                                      CAST(:sizes AS integer[])) AS file (object_key, shop_id, vehicle_id, size_bytes)
                        ON CONFLICT (object_key) DO NOTHING""")
                .param("keys", files.stream().map(DiscardedFile::key).toArray(String[]::new))
                .param(
                        "shops",
                        files.stream().map(file -> file.shopId().toString()).toArray(String[]::new))
                .param(
                        "vehicles",
                        files.stream()
                                .map(file -> Objects.toString(file.vehicleId(), null))
                                .toArray(String[]::new))
                .param("sizes", files.stream().map(DiscardedFile::sizeBytes).toArray(Integer[]::new))
                .param("due", SqlTime.utc(due))
                .update();
        return due;
    }

    void replaceAttachmentsOfVehicle(UUID shopId, UUID vehicleId, Duration after) {
        replaceAttachments("vehicle_id", shopId, vehicleId, after);
    }

    void replaceAttachmentsOfRecord(UUID shopId, UUID serviceRecordId, Duration after) {
        replaceAttachments("service_record_id", shopId, serviceRecordId, after);
    }

    /** With the keys of {@link FileStorage#keyOf}. */
    private void replaceAttachments(String column, UUID shopId, UUID id, Duration after) {
        jdbc.sql("""
                        WITH gone AS (
                            DELETE FROM attachments WHERE shop_id = :shopId AND %s = :id
                            RETURNING id, shop_id, vehicle_id, size_bytes)
                        INSERT INTO stored_object_deletions (object_key, due_at, shop_id, vehicle_id, size_bytes)
                        SELECT shop_id || '/' || id, :due, shop_id, vehicle_id, size_bytes FROM gone
                        ON CONFLICT (object_key) DO NOTHING""".formatted(column))
                .param("shopId", shopId)
                .param("id", id)
                .param("due", SqlTime.utc(clock.instant().plus(after)))
                .update();
    }

    /** How much of a shop is still there although it is deleted, in bytes. */
    long sumWaiting(UUID shopId) {
        return jdbc.sql("SELECT coalesce(sum(size_bytes), 0) FROM stored_object_deletions WHERE shop_id = :shopId")
                .param("shopId", shopId)
                .query(Long.class)
                .single();
    }

    /**
     * Only as it was scheduled: the job changes the time when it takes an object, and then nothing can bring it back.
     *
     * @return whether the object stays
     */
    boolean cancel(String key, Instant due) {
        return jdbc.sql("DELETE FROM stored_object_deletions WHERE object_key = :key AND due_at = :due")
                        .param("key", key)
                        .param("due", SqlTime.utc(due))
                        .update()
                == 1;
    }

    /**
     * Takes what is due, and in the same statement makes it due again later. So no other instance of the API takes it
     * now, and it is tried again whatever happens to this one.
     */
    List<String> takeDue() {
        Instant now = clock.instant();
        return jdbc.sql("""
                        WITH due AS MATERIALIZED (
                            SELECT object_key FROM stored_object_deletions WHERE due_at <= :now
                             ORDER BY due_at LIMIT 100 FOR UPDATE SKIP LOCKED)
                        UPDATE stored_object_deletions AS d SET due_at = :nextTry
                          FROM due WHERE d.object_key = due.object_key
                        RETURNING d.object_key""")
                .param("now", SqlTime.utc(now))
                .param("nextTry", SqlTime.utc(now.plus(NEXT_TRY)))
                .query(String.class)
                .list();
    }

    void close(String key) {
        jdbc.sql("DELETE FROM stored_object_deletions WHERE object_key = :key")
                .param("key", key)
                .update();
    }
}
