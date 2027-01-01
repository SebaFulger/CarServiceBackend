package com.carservice.storage;

import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Asks another machine, and gives up on it after some time. A timeout on the socket is not enough: it counts only while
 * reading, so a machine that takes the connection and then nothing more would hold the sender without end.
 */
final class TimeLimit {

    private TimeLimit() {}

    /** @throws Exception what the question threw, or a {@link TimeoutException} */
    static <T> T within(Duration limit, Callable<T> question) throws Exception {
        var answer = new FutureTask<>(question);
        // Interrupting a virtual thread closes the socket it waits for. An ordinary one would go on waiting.
        Thread.ofVirtual().start(answer);
        try {
            return answer.get(limit.toMillis(), TimeUnit.MILLISECONDS);
        } catch (ExecutionException e) {
            throw e.getCause() instanceof Exception failure ? failure : e;
        } finally {
            answer.cancel(true);
        }
    }
}
