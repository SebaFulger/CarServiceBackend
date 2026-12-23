package com.carservice.support;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Lets requests meet at one row in a known order, so that a race can be tested without luck. The row is locked first,
 * each request gets stuck behind it, and PostgreSQL then serves them in the order they came.
 */
public final class RowQueue {

    private static final Duration PATIENCE = Duration.ofSeconds(10);

    private final JdbcClient jdbc;
    private final TransactionTemplate transaction;

    RowQueue(DataSource dataSource) {
        this.jdbc = JdbcClient.create(dataSource);
        this.transaction = new TransactionTemplate(new JdbcTransactionManager(dataSource));
    }

    /** Each request holds a database connection while it waits, so stay well below the size of the pool. */
    public List<ApiResponse> at(String table, UUID row, List<Supplier<ApiResponse>> requests) {
        try (var threads = Executors.newFixedThreadPool(requests.size())) {
            List<Future<ApiResponse>> answers = transaction.execute(status -> {
                jdbc.sql("SELECT id FROM " + table + " WHERE id = ? FOR UPDATE")
                        .param(row)
                        .query(UUID.class)
                        .single();
                List<Future<ApiResponse>> sent = new ArrayList<>();
                for (Supplier<ApiResponse> request : requests) {
                    sent.add(threads.submit(request::get));
                    waitUntilStuck(sent);
                }
                return sent;
            });
            return answers.stream().map(Race::answer).toList();
        }
    }

    /** A request that needs no lock is simply done. Whether that was right shows in what it left behind. */
    private void waitUntilStuck(List<Future<ApiResponse>> sent) {
        Instant deadline = Instant.now().plus(PATIENCE);
        while (sent.stream().filter(answer -> !answer.isDone()).count() > stuck()) {
            if (Instant.now().isAfter(deadline)) {
                throw new AssertionError("Request " + sent.size() + " is neither done nor waiting for a lock");
            }
            try {
                Thread.sleep(5);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
    }

    private long stuck() {
        return jdbc.sql("SELECT count(DISTINCT pid) FROM pg_locks WHERE NOT granted")
                .query(Long.class)
                .single();
    }
}
