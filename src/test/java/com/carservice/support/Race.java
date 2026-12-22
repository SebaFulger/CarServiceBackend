package com.carservice.support;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;

/** Sends several requests at the same moment and collects the answers, in the order of the calls. */
public final class Race {

    private Race() {}

    @SafeVarargs
    public static List<ApiResponse> between(Supplier<ApiResponse>... calls) {
        return run(Arrays.asList(calls));
    }

    public static List<ApiResponse> of(int times, Supplier<ApiResponse> call) {
        return run(Collections.nCopies(times, call));
    }

    private static List<ApiResponse> run(List<Supplier<ApiResponse>> calls) {
        var ready = new CountDownLatch(calls.size());
        try (var threads = Executors.newFixedThreadPool(calls.size())) {
            List<Future<ApiResponse>> answers = calls.stream()
                    .map(call -> threads.submit(() -> {
                        ready.countDown();
                        ready.await();
                        return call.get();
                    }))
                    .toList();
            return answers.stream().map(Race::answer).toList();
        }
    }

    private static ApiResponse answer(Future<ApiResponse> future) {
        try {
            return future.get();
        } catch (ExecutionException e) {
            throw new IllegalStateException(e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
