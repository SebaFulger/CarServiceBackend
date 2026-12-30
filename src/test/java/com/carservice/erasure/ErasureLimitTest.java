package com.carservice.erasure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.carservice.erasure.ErasureLimit.Refusal;
import com.carservice.erasure.Erasures.ErasedCustomer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Limit;

class ErasureLimitTest {

    private static final Instant NOW = Instant.parse("2026-12-30T12:00:00Z");
    private static final Instant THIRTY_DAYS_AGO = NOW.minus(Duration.ofDays(30));
    private static final UUID SHOP = UUID.randomUUID();
    private static final UUID CUSTOMER = UUID.randomUUID();
    private static final int LIMIT = 5;

    private final Erasures erasures = mock();
    private final GiverRepository givers = mock();
    private final ErasureLimit limit =
            new ErasureLimit(erasures, givers, new ErasureProperties(LIMIT), Clock.fixed(NOW, ZoneOffset.UTC));

    private final List<Instant> gifts = new ArrayList<>();
    private final List<ErasedCustomer> erased = new ArrayList<>();

    /** As the database does: the newest first, and no more than asked for. */
    @BeforeEach
    void readTheLog() {
        when(givers.findLastGifts(CUSTOMER, THIRTY_DAYS_AGO, Limit.of(LIMIT)))
                .thenAnswer(call -> gifts.stream()
                        .sorted(Comparator.reverseOrder())
                        .limit(LIMIT)
                        .toList());
        when(erasures.findErasedCustomers(SHOP, NOW.minus(Duration.ofDays(1)))).thenReturn(erased);
    }

    @Test
    void countsEachErasureOfTheLastDay() {
        for (int hours = 1; hours < LIMIT; hours++) {
            erase(0, Duration.ofHours(hours));
        }
        assertThat(check()).isEmpty();

        erase(0, Duration.ofHours(20));

        assertRefused(ErasureRefusal.DAILY_LIMIT, Duration.ofHours(4));
    }

    @Test
    void countsEveryGiver() {
        give(4, Duration.ofDays(1));
        assertThat(check()).isEmpty();

        give(1, Duration.ofDays(2));

        assertRefused(ErasureRefusal.VEHICLES_MOVED, Duration.ofDays(28));
    }

    /** The fifth newest has to be over. That there are older ones does not matter. */
    @Test
    void saysWhenEnoughOfTheChangesAreOver() {
        for (int days = 1; days <= 8; days++) {
            give(1, Duration.ofDays(days));
        }

        assertRefused(ErasureRefusal.VEHICLES_MOVED, Duration.ofDays(25));
    }

    /** Otherwise five erasures could take the vehicles of twenty-five customers. */
    @Test
    void weighsEarlierErasuresWithTheirOwnGivers() {
        erase(4, Duration.ofHours(1));

        assertRefused(ErasureRefusal.DAILY_LIMIT, Duration.ofHours(23));
    }

    /** That takes a look at the whole month of the shop, and nothing can change it any more. */
    @Test
    void weighsAnEarlierErasureOnlyOnce() {
        erase(1, Duration.ofHours(1));
        erase(1, Duration.ofHours(2));

        for (int i = 0; i < 10; i++) {
            assertThat(check()).isEmpty();
        }

        verify(givers, times(2)).countGiversTo(any(), any());
    }

    /** Four changes and one erasure. When the changes are over, the erasure has long been. */
    @Test
    void waitsOnlyUntilBothTogetherFit() {
        give(2, Duration.ofDays(30).minusHours(3));
        give(2, Duration.ofDays(1));
        erase(0, Duration.ofHours(10));

        assertRefused(ErasureRefusal.DAILY_LIMIT, Duration.ofHours(3));
    }

    private Optional<Refusal> check() {
        return limit.check(SHOP, CUSTOMER);
    }

    private void assertRefused(ErasureRefusal reason, Duration retryAfter) {
        assertThat(check()).contains(new Refusal(reason, retryAfter));
    }

    private void give(int others, Duration ago) {
        gifts.addAll(Collections.nCopies(others, NOW.minus(ago)));
    }

    /** With as many givers as there were in the 30 days before it. */
    private void erase(int others, Duration ago) {
        UUID customer = UUID.randomUUID();
        Instant time = NOW.minus(ago);
        erased.add(new ErasedCustomer(customer, time));
        when(givers.countGiversTo(customer, time.minus(Duration.ofDays(30)))).thenReturn(others);
    }
}
