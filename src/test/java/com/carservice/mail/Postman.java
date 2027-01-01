package com.carservice.mail;

import com.carservice.common.time.SqlTime;
import java.time.Clock;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Runs the job that sends emails, which does not run by itself in tests, until nothing is due. */
public final class Postman {

    private final EmailJob job;
    private final JdbcClient jdbc;
    private final Clock clock;

    Postman(EmailJob job, JdbcClient jdbc, Clock clock) {
        this.job = job;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public void deliver() {
        while (somethingIsDue()) {
            job.sendDue();
        }
    }

    private boolean somethingIsDue() {
        return jdbc.sql("SELECT EXISTS (SELECT FROM outgoing_emails WHERE sent_at IS NULL AND due_at <= ?)")
                .param(SqlTime.utc(clock.instant()))
                .query(Boolean.class)
                .single();
    }
}
