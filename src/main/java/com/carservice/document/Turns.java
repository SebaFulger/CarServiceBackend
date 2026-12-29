package com.carservice.document;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import java.time.Duration;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * Lets only a few do something expensive at the same time. The others wait for a while, in the order they came, so that
 * a rush makes documents slow and nothing else.
 */
final class Turns {

    private static final Duration COME_BACK_AFTER = Duration.ofSeconds(10);

    private final Semaphore free;
    private final Duration timeout;

    Turns(int atOnce, Duration timeout) {
        this.free = new Semaphore(atOnce, true);
        this.timeout = timeout;
    }

    /** @throws ApiException with RATE_LIMITED if nobody finishes in time. Otherwise end it, or it is never free again. */
    Turn take() {
        try {
            if (free.tryAcquire(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                return free::release;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        throw ApiException.tryAgainAfter(ErrorCode.RATE_LIMITED, COME_BACK_AFTER);
    }

    interface Turn extends AutoCloseable {
        @Override
        void close();
    }
}
