package com.carservice.storage;

import com.carservice.common.time.SqlTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** The objects that have to go, and when. Belongs to no shop, because the shop may be gone by then. */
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
    public Instant schedule(Collection<String> keys, Duration after) {
        Instant due = clock.instant().plus(after);
        jdbc.sql("""
                        INSERT INTO stored_object_deletions (object_key, due_at)
                        SELECT unnest(CAST(:keys AS varchar[])), :due ON CONFLICT (object_key) DO NOTHING""")
                .param("keys", keys.toArray(String[]::new))
                .param("due", SqlTime.utc(due))
                .update();
        return due;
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
