package com.carservice.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

class TurnsTest {

    @Test
    void refusesWhoeverWaitsTooLongAndSaysWhenToComeBack() {
        var turns = new Turns(2, Duration.ofMillis(10));
        turns.take();
        turns.take();

        assertThatExceptionOfType(ApiException.class).isThrownBy(turns::take).satisfies(refusal -> {
            assertThat(refusal.code()).isEqualTo(ErrorCode.RATE_LIMITED);
            assertThat(refusal.retryAfter()).contains("10");
        });
    }

    @Test
    void givesTheTurnToWhoeverWaitsOnceItIsFree() {
        var turns = new Turns(1, Duration.ofMinutes(1));
        Turns.Turn first = turns.take();
        CompletableFuture<Void> second =
                CompletableFuture.runAsync(() -> turns.take().close());

        first.close();

        assertThat(second).succeedsWithin(Duration.ofSeconds(10));
        turns.take().close();
    }
}
