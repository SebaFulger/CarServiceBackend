package com.carservice.push;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ShopTurnsTest {

    private static final UUID BUSY = UUID.randomUUID();
    private static final UUID OTHER = UUID.randomUUID();

    private final List<String> done = new CopyOnWriteArrayList<>();
    private final CountDownLatch answer = new CountDownLatch(1);
    private ShopTurns turns = new ShopTurns(1);
    private volatile boolean begun;

    @AfterEach
    void stop() {
        answer.countDown();
        turns.stop();
    }

    @Test
    void dropsWhatIsTooMuchOfOneShopAndNothingOfAnother() {
        turns.add(BUSY, this::waitForAnAnswer);
        // From then on it no longer waits.
        await().until(() -> begun);
        for (int i = 0; i < ShopTurns.MOST_WAITING + 5; i++) {
            turns.add(BUSY, () -> done.add("busy"));
        }
        turns.add(OTHER, () -> done.add("other"));

        answer.countDown();

        await().untilAsserted(() -> assertThat(done).hasSize(ShopTurns.MOST_WAITING + 1));
        assertThat(done).contains("other");
        assertThat(Collections.frequency(done, "busy")).isEqualTo(ShopTurns.MOST_WAITING);
    }

    @Test
    void letsAShopWaitForOnePieceOfAnotherAndNotForAll() {
        turns.add(UUID.randomUUID(), this::waitForAnAnswer);
        for (int i = 0; i < 3; i++) {
            turns.add(BUSY, () -> done.add("busy"));
        }
        turns.add(OTHER, () -> done.add("other"));

        answer.countDown();

        await().untilAsserted(() -> assertThat(done).containsExactly("busy", "other", "busy", "busy"));
    }

    /** Apple or Google may take ten seconds for each phone. */
    @Test
    void leavesAThreadToTheOthersHoweverSlowOneShopIs() {
        turns.stop();
        turns = new ShopTurns(2);
        turns.add(BUSY, this::waitForAnAnswer);
        turns.add(BUSY, this::waitForAnAnswer);
        turns.add(OTHER, () -> done.add("other"));

        await().untilAsserted(() -> assertThat(done).containsExactly("other"));
    }

    @Test
    void goesOnAfterAFailure() {
        turns.add(BUSY, () -> {
            throw new IllegalStateException("This one is broken");
        });
        turns.add(BUSY, () -> done.add("busy"));

        // The failure ends the thread that had it, and would end the waiting too.
        await().dontCatchUncaughtExceptions()
                .untilAsserted(() -> assertThat(done).containsExactly("busy"));
    }

    private void waitForAnAnswer() {
        begun = true;
        try {
            answer.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
