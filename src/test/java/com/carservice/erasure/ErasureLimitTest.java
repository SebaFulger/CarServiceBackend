package com.carservice.erasure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditHistory;
import com.carservice.audit.AuditSubject;
import com.carservice.audit.PastChange;
import com.carservice.erasure.ErasureLimit.Refusal;
import com.carservice.erasure.Erasures.ErasedCustomer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ErasureLimitTest {

    private static final Instant NOW = Instant.parse("2026-12-30T12:00:00Z");
    private static final UUID SHOP = UUID.randomUUID();
    private static final UUID CUSTOMER = UUID.randomUUID();
    private static final int LIMIT = 5;

    private final Erasures erasures = mock();
    private final AuditHistory history = mock();
    private final ErasureLimit limit =
            new ErasureLimit(erasures, history, new ErasureProperties(LIMIT), Clock.fixed(NOW, ZoneOffset.UTC));

    private final List<PastChange> log = new ArrayList<>();
    private final List<ErasedCustomer> erased = new ArrayList<>();

    @BeforeEach
    void readTheLog() {
        Instant since = NOW.minus(Duration.ofDays(31));
        Set<AuditAction> actions = Set.of(AuditAction.CUSTOMER_CHANGED, AuditAction.CUSTOMER_CORRECTED);
        when(history.findChangesOf(AuditSubject.VEHICLE, actions, "customerId", since))
                .thenAnswer(call -> log.stream()
                        .filter(change -> change.at().isAfter(since))
                        .sorted(Comparator.comparing(PastChange::at))
                        .toList());
        when(erasures.findErasedCustomers(SHOP, NOW.minus(Duration.ofDays(1)))).thenReturn(erased);
    }

    @Test
    void countsEachErasureOfTheLastDay() {
        for (int hours = 1; hours < LIMIT; hours++) {
            erase(UUID.randomUUID(), Duration.ofHours(hours));
        }
        assertThat(check()).isEmpty();

        erase(UUID.randomUUID(), Duration.ofHours(20));

        assertRefused(ErasureRefusal.DAILY_LIMIT, Duration.ofHours(4));
    }

    @Test
    void countsEveryOtherCustomerOnceHoweverManyVehiclesTheyHad() {
        UUID other = UUID.randomUUID();
        for (int i = 0; i < 10; i++) {
            move(UUID.randomUUID(), other, CUSTOMER, Duration.ofDays(1));
        }
        giveFromOthers(3, CUSTOMER, Duration.ofDays(1));
        assertThat(check()).isEmpty();

        giveFromOthers(1, CUSTOMER, Duration.ofDays(1));

        assertRefused(ErasureRefusal.VEHICLES_MOVED, Duration.ofDays(29));
    }

    @Test
    void countsEachVehicleThatHadNobody() {
        for (int i = 0; i < 4; i++) {
            move(UUID.randomUUID(), null, CUSTOMER, Duration.ofDays(2));
        }
        assertThat(check()).isEmpty();

        move(UUID.randomUUID(), null, CUSTOMER, Duration.ofDays(2));

        assertRefused(ErasureRefusal.VEHICLES_MOVED, Duration.ofDays(28));
    }

    /** The third customer counts too, because they had the vehicles as well. */
    @Test
    void countsWhoeverIsBehindADetour() {
        UUID between = UUID.randomUUID();
        for (int i = 0; i < 4; i++) {
            UUID car = UUID.randomUUID();
            move(car, UUID.randomUUID(), between, Duration.ofDays(3));
            move(car, between, CUSTOMER, Duration.ofDays(2));
        }

        assertRefused(ErasureRefusal.VEHICLES_MOVED, Duration.ofDays(27));
    }

    @Test
    void countsOnlyVehiclesThatTheCustomerStillHasAndNeverThemselves() {
        for (int i = 0; i < 10; i++) {
            UUID back = UUID.randomUUID();
            UUID other = UUID.randomUUID();
            move(back, other, CUSTOMER, Duration.ofDays(3));
            move(back, CUSTOMER, other, Duration.ofDays(2));
        }
        UUID own = UUID.randomUUID();
        UUID friend = UUID.randomUUID();
        move(own, CUSTOMER, friend, Duration.ofDays(3));
        move(own, friend, CUSTOMER, Duration.ofDays(2));
        giveFromOthers(3, CUSTOMER, Duration.ofDays(1));
        assertThat(check()).isEmpty();

        giveFromOthers(1, CUSTOMER, Duration.ofDays(1));

        assertThat(check()).isPresent();
    }

    @Test
    void forgetsChangesAfterThirtyDays() {
        giveFromOthers(10, CUSTOMER, Duration.ofDays(30));

        assertThat(check()).isEmpty();
    }

    /** The fifth newest has to be over. That the others are older or newer does not matter. */
    @Test
    void saysWhenEnoughOfTheChangesAreOver() {
        for (int days = 1; days <= 8; days++) {
            giveFromOthers(1, CUSTOMER, Duration.ofDays(days));
        }

        assertRefused(ErasureRefusal.VEHICLES_MOVED, Duration.ofDays(25));
    }

    /** Otherwise five erasures could take the vehicles of twenty-five customers. */
    @Test
    void weighsEarlierErasuresWithTheirOwnGivers() {
        UUID earlier = UUID.randomUUID();
        giveFromOthers(4, earlier, Duration.ofDays(2));
        erase(earlier, Duration.ofHours(1));

        assertRefused(ErasureRefusal.DAILY_LIMIT, Duration.ofHours(23));
    }

    /** What counted then still does, although it is 30 days old by now. */
    @Test
    void weighsAnEarlierErasureAsOfItsOwnTime() {
        UUID earlier = UUID.randomUUID();
        giveFromOthers(4, earlier, Duration.ofDays(30).plusHours(1));
        erase(earlier, Duration.ofHours(2));

        assertRefused(ErasureRefusal.DAILY_LIMIT, Duration.ofHours(22));
    }

    /** Four changes and one erasure. When the changes are over, the erasure has long been. */
    @Test
    void waitsOnlyUntilBothTogetherFit() {
        giveFromOthers(2, CUSTOMER, Duration.ofDays(30).minusHours(3));
        giveFromOthers(2, CUSTOMER, Duration.ofDays(1));
        erase(UUID.randomUUID(), Duration.ofHours(10));

        assertRefused(ErasureRefusal.DAILY_LIMIT, Duration.ofHours(3));
    }

    private Optional<Refusal> check() {
        return limit.check(SHOP, CUSTOMER);
    }

    private void assertRefused(ErasureRefusal reason, Duration retryAfter) {
        assertThat(check()).contains(new Refusal(reason, retryAfter));
    }

    private void giveFromOthers(int others, UUID customer, Duration ago) {
        for (int i = 0; i < others; i++) {
            move(UUID.randomUUID(), UUID.randomUUID(), customer, ago);
        }
    }

    private void move(UUID vehicle, @Nullable UUID from, UUID to, Duration ago) {
        log.add(new PastChange(vehicle, from == null ? null : from.toString(), to.toString(), NOW.minus(ago)));
    }

    private void erase(UUID customer, Duration ago) {
        erased.add(new ErasedCustomer(customer, NOW.minus(ago)));
    }
}
