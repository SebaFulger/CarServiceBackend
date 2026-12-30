package com.carservice.requestkey;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ApiFieldError;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.error.FieldErrorCode;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RequestKeysTest {

    private static final Instant NOW = Instant.parse("2026-12-30T12:00:00Z");
    private static final SignedInUser ME =
            new SignedInUser(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), Role.MECHANIC);
    private static final UUID KEY = UUID.randomUUID();
    private static final UUID MADE = UUID.randomUUID();

    private final RequestKeyRepository stored = mock();
    private final Supplier<UUID> work = mock();
    private final Clock clock = mock();
    private final RequestKeys keys = new RequestKeys(stored, new RequestKeyProperties(2), clock);

    @BeforeEach
    void setTheClock() {
        when(clock.instant()).thenReturn(NOW);
    }

    /** Whoever comes second has to wait before the work begins, and not after it. */
    @Test
    void writesTheKeyBeforeTheWorkAndTheResultAfterIt() {
        when(stored.insertIfNew(any(), eq(ME.shopId()), eq(KEY), eq(KeyedOperation.CREATE_VEHICLE), eq(NOW)))
                .thenReturn(1);
        when(work.get()).thenReturn(MADE);

        assertThat(keys.once(ME, KEY, KeyedOperation.CREATE_VEHICLE, work)).isEqualTo(MADE);

        var order = inOrder(stored, work);
        order.verify(stored).insertIfNew(any(), eq(ME.shopId()), eq(KEY), eq(KeyedOperation.CREATE_VEHICLE), eq(NOW));
        order.verify(work).get();
        order.verify(stored).setResult(KEY, MADE);
    }

    @Test
    void doesNothingForAKeyThatHasDoneItsWork() {
        store(KeyedOperation.CREATE_VEHICLE);

        assertThat(keys.once(ME, KEY, KeyedOperation.CREATE_VEHICLE, work)).isEqualTo(MADE);

        verifyNoInteractions(work);
    }

    @Test
    void refusesAKeyOfAnotherOperationOrAnotherThing() {
        store(KeyedOperation.UPDATE_SERVICE_RECORD);

        assertRefused(() -> keys.once(ME, KEY, KeyedOperation.CREATE_VEHICLE, work));
        assertRefused(() -> keys.once(ME, KEY, KeyedOperation.UPDATE_SERVICE_RECORD, UUID.randomUUID(), work::get));

        verifyNoInteractions(work);
    }

    @Test
    void doesTheWorkOfARequestWithoutAKeyEachTime() {
        when(work.get()).thenReturn(MADE);

        assertThat(keys.once(ME, null, KeyedOperation.CREATE_VEHICLE, work)).isEqualTo(MADE);

        verifyNoInteractions(stored);
    }

    /** Not of a repeat, which takes no more room. And not for the whole day: half of it frees one of two places. */
    @Test
    void refusesMoreNewKeysThanAShopMayUseInADay() {
        when(stored.insertIfNew(any(), any(), any(), any(), any())).thenReturn(1);
        useANewKey(ME);
        useANewKey(ME);

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> useANewKey(ME))
                .satisfies(refusal -> {
                    assertThat(refusal.code()).isEqualTo(ErrorCode.RATE_LIMITED);
                    assertThat(refusal.retryAfter()).contains("43200");
                });
        verify(work, times(2)).get();

        useANewKey(new SignedInUser(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), Role.MECHANIC));
        when(clock.instant()).thenReturn(NOW.plus(Duration.ofHours(12)));
        useANewKey(ME);
        when(stored.insertIfNew(any(), any(), any(), any(), any())).thenReturn(0);
        store(KeyedOperation.CREATE_VEHICLE);
        assertThat(keys.once(ME, KEY, KeyedOperation.CREATE_VEHICLE, work)).isEqualTo(MADE);
    }

    @Test
    void forgetsKeysAfterThirtyDays() {
        keys.deleteOld();

        verify(stored).deleteOlderThan(Instant.parse("2026-11-30T12:00:00Z"));
    }

    private void useANewKey(SignedInUser caller) {
        keys.once(caller, UUID.randomUUID(), KeyedOperation.CREATE_VEHICLE, work);
    }

    private void store(KeyedOperation operation) {
        RequestKey used = mock();
        when(used.getOperation()).thenReturn(operation);
        when(used.getResult()).thenReturn(MADE);
        when(stored.findByKey(KEY)).thenReturn(Optional.of(used));
    }

    private static void assertRefused(Runnable call) {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(call::run)
                .satisfies(refusal -> assertThat(refusal.fieldErrors())
                        .containsExactly(new ApiFieldError("Idempotency-Key", FieldErrorCode.INVALID_VALUE)));
    }
}
