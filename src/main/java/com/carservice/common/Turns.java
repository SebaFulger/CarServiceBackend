package com.carservice.common;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * Lets only a few do something expensive at the same time, and of those only some for one shop. The others wait for a
 * while, in the order they came, so that a rush makes this one thing slow and nothing else.
 */
public final class Turns {

    private static final Duration COME_BACK_AFTER = Duration.ofSeconds(10);

    private final Semaphore all;
    private final Duration timeout;

    /** Whoever holds a turn keeps the one of the shop in here. After that nobody needs it any more. */
    private final LoadingCache<UUID, Semaphore> shops;

    /** @param timeout for the turn of the shop and the one among all shops together */
    public Turns(int atOnce, int perShop, Duration timeout) {
        this.all = new Semaphore(atOnce, true);
        this.timeout = timeout;
        this.shops = Caffeine.newBuilder().weakValues().build(shop -> new Semaphore(perShop, true));
    }

    /** @throws ApiException with RATE_LIMITED if nobody finishes in time. Otherwise end it, or it is never free again. */
    public Turn take(UUID shopId) {
        long deadline = System.nanoTime() + timeout.toNanos();
        Semaphore ofShop = shops.get(shopId);
        waitFor(ofShop, deadline);
        try {
            waitFor(all, deadline);
        } catch (ApiException e) {
            ofShop.release();
            throw e;
        }
        return () -> {
            all.release();
            ofShop.release();
        };
    }

    private static void waitFor(Semaphore free, long deadline) {
        try {
            if (free.tryAcquire(deadline - System.nanoTime(), TimeUnit.NANOSECONDS)) {
                return;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        throw ApiException.tryAgainAfter(ErrorCode.RATE_LIMITED, COME_BACK_AFTER);
    }

    public interface Turn extends AutoCloseable {
        @Override
        void close();
    }
}
