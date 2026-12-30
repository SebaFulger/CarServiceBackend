package com.carservice.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

class TurnsTest {

    private static final UUID SHOP = UUID.randomUUID();
    private static final UUID OTHER_SHOP = UUID.randomUUID();

    @Test
    void refusesWhoeverWaitsTooLongAndSaysWhenToComeBack() {
        var turns = new Turns(2, 2, Duration.ofMillis(10));
        turns.take(SHOP);
        turns.take(OTHER_SHOP);

        assertRefused(turns, SHOP);
    }

    @Test
    void leavesRoomForOtherShops() {
        var turns = new Turns(3, 2, Duration.ofMillis(10));
        Turns.Turn first = turns.take(SHOP);
        turns.take(SHOP);

        assertRefused(turns, SHOP);
        turns.take(OTHER_SHOP);
        // The shop that is refused now has not used up a turn of its own.
        assertRefused(turns, UUID.randomUUID());

        first.close();
        turns.take(SHOP).close();
    }

    @Test
    void givesTheTurnToWhoeverWaitsOnceItIsFree() {
        var turns = new Turns(1, 1, Duration.ofMinutes(1));
        Turns.Turn first = turns.take(SHOP);
        CompletableFuture<Void> second =
                CompletableFuture.runAsync(() -> turns.take(OTHER_SHOP).close());

        first.close();

        assertThat(second).succeedsWithin(Duration.ofSeconds(10));
        turns.take(SHOP).close();
    }

    /** First for a turn of the shop, then for one among all. The callers count on the time that they have set. */
    @Test
    void doesNotWaitTwiceAsLongForTwoTurns() throws InterruptedException {
        var turns = new Turns(2, 1, Duration.ofSeconds(2));
        Turns.Turn first = turns.take(SHOP);
        turns.take(OTHER_SHOP);
        // Next in line for what the first one gives back.
        CompletableFuture<Void> second = CompletableFuture.runAsync(() -> turns.take(UUID.randomUUID()));
        Instant start = Instant.now();
        CompletableFuture<Void> third = CompletableFuture.runAsync(() -> assertRefused(turns, SHOP));
        Thread.sleep(Duration.ofMillis(1500));

        first.close();

        assertThat(second).succeedsWithin(Duration.ofSeconds(1));
        assertThat(third).succeedsWithin(Duration.ofSeconds(10));
        assertThat(Duration.between(start, Instant.now())).isLessThan(Duration.ofSeconds(3));
    }

    private static void assertRefused(Turns turns, UUID shop) {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> turns.take(shop))
                .satisfies(refusal -> {
                    assertThat(refusal.code()).isEqualTo(ErrorCode.RATE_LIMITED);
                    assertThat(refusal.retryAfter()).contains("10");
                });
    }
}
