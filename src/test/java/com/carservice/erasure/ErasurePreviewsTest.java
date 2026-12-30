package com.carservice.erasure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class ErasurePreviewsTest {

    private static final SignedInUser ME =
            new SignedInUser(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), Role.OWNER);
    private static final UUID CUSTOMER = UUID.randomUUID();
    private static final CustomerErasureResponse ANSWER = new CustomerErasureResponse(1, 2, 3, null);

    private final CustomerErasingService erasing = mock();
    private final ErasurePreviews previews = new ErasurePreviews(erasing);

    @Test
    void countsOnceForAllWhoAskTheSameMeanwhile() throws Exception {
        var counting = new CountDownLatch(1);
        var goOn = new CountDownLatch(1);
        when(erasing.preview(ME, CUSTOMER)).thenAnswer(call -> {
            counting.countDown();
            goOn.await();
            return ANSWER;
        });
        var threads = new ArrayList<Thread>();
        try (var callers = Executors.newFixedThreadPool(10, work -> {
            var thread = new Thread(work);
            threads.add(thread);
            return thread;
        })) {
            List<Future<CustomerErasureResponse>> answers = new ArrayList<>();
            answers.add(callers.submit(() -> previews.preview(ME, CUSTOMER)));
            counting.await();
            for (int i = 0; i < 9; i++) {
                answers.add(callers.submit(() -> previews.preview(ME, CUSTOMER)));
            }
            await().until(() -> threads.stream().allMatch(thread -> thread.getState() == Thread.State.WAITING));

            goOn.countDown();

            for (Future<CustomerErasureResponse> answer : answers) {
                assertThat(answer.get()).isEqualTo(ANSWER);
            }
        }
        verify(erasing).preview(ME, CUSTOMER);
    }

    /** After an erasure or a change it may be another one. */
    @Test
    void keepsNoAnswer() {
        when(erasing.preview(ME, CUSTOMER)).thenReturn(ANSWER);

        previews.preview(ME, CUSTOMER);
        previews.preview(ME, CUSTOMER);

        verify(erasing, times(2)).preview(ME, CUSTOMER);
    }

    @Test
    void passesARefusalOn() {
        when(erasing.preview(ME, CUSTOMER)).thenThrow(new ApiException(ErrorCode.CUSTOMER_NOT_FOUND));

        for (int i = 0; i < 3; i++) {
            assertThatExceptionOfType(ApiException.class)
                    .isThrownBy(() -> previews.preview(ME, CUSTOMER))
                    .extracting(ApiException::code)
                    .isEqualTo(ErrorCode.CUSTOMER_NOT_FOUND);
        }
    }

    /** Or a few people could take all connections to the database from the other shops. */
    @Test
    void countsForOneCustomerOfAShopAtATime() throws Exception {
        var atOnce = new AtomicInteger();
        var most = new AtomicInteger();
        List<UUID> customers = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        for (UUID customer : customers) {
            when(erasing.preview(ME, customer)).thenAnswer(call -> {
                most.accumulateAndGet(atOnce.incrementAndGet(), Math::max);
                Thread.sleep(50);
                atOnce.decrementAndGet();
                return ANSWER;
            });
        }
        try (var callers = Executors.newFixedThreadPool(customers.size())) {
            for (var answer : customers.stream()
                    .map(customer -> callers.submit(() -> previews.preview(ME, customer)))
                    .toList()) {
                assertThat(answer.get()).isEqualTo(ANSWER);
            }
        }

        assertThat(most).hasValue(1);
    }
}
