package com.carservice.storage;

import com.carservice.common.time.SqlTime;
import java.time.Clock;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Runs the job that deletes files, which does not run by itself in tests, until nothing is due. */
public final class StorageCleaner {

    private final DeletionJob job;
    private final JdbcClient jdbc;
    private final Clock clock;

    StorageCleaner(DeletionJob job, JdbcClient jdbc, Clock clock) {
        this.job = job;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public void deleteDue() {
        while (somethingIsDue()) {
            job.deleteDue();
        }
    }

    private boolean somethingIsDue() {
        return jdbc.sql("SELECT EXISTS (SELECT FROM stored_object_deletions WHERE due_at <= ?)")
                .param(SqlTime.utc(clock.instant()))
                .query(Boolean.class)
                .single();
    }
}
