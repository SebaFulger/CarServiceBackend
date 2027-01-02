package com.carservice.push;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Work that all shops share a few threads for. Each shop has one piece of it done and then goes to the end of the line,
 * so however much one of them has, it holds one thread, and the others wait for one piece of it and not for all.
 */
final class ShopTurns {

    /**
     * For each shop. People give out jobs one at a time, and a message takes a fraction of a second. So this many only
     * wait if Apple or Google do not answer, and what comes on top would be too late anyway: it is dropped.
     */
    static final int MOST_WAITING = 20;

    /** Every shop that has a turn coming or is having it, also if nothing else of it waits. */
    private final Map<UUID, Queue<Runnable>> waiting = new HashMap<>();

    private final ExecutorService threads;

    ShopTurns(int atOnce) {
        threads = new ThreadPoolExecutor(
                atOnce,
                atOnce,
                0,
                TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(),
                Thread.ofPlatform().daemon().name("push-", 1).factory(),
                // Only once it is stopped. Until then the line has room for every shop.
                new ThreadPoolExecutor.DiscardPolicy());
    }

    synchronized void add(UUID shopId, Runnable work) {
        Queue<Runnable> ofShop = waiting.get(shopId);
        if (ofShop == null) {
            ofShop = new ArrayDeque<>();
            waiting.put(shopId, ofShop);
            threads.execute(() -> takeTurn(shopId));
        }
        if (ofShop.size() < MOST_WAITING) {
            ofShop.add(work);
        }
    }

    void stop() {
        threads.shutdown();
    }

    private void takeTurn(UUID shopId) {
        try {
            next(shopId).run();
        } finally {
            endTurn(shopId);
        }
    }

    private synchronized Runnable next(UUID shopId) {
        return waiting.get(shopId).remove();
    }

    private synchronized void endTurn(UUID shopId) {
        if (waiting.get(shopId).isEmpty()) {
            waiting.remove(shopId);
        } else {
            threads.execute(() -> takeTurn(shopId));
        }
    }
}
