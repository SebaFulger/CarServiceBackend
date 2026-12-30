package com.carservice.erasure;

import com.carservice.common.Turns;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.tenancy.SignedInUser;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import org.springframework.stereotype.Component;

/**
 * Answers the question before an erasure. How long that takes grows with the log of the shop, so whoever asks the same
 * while it is being counted gets the same answer, and other questions of the shop take turns. Those who wait hold no
 * connection to the database.
 */
@Component
public class ErasurePreviews {

    private static final int AT_ONCE = 4;
    private static final int PER_SHOP = 1;
    private static final Duration TURN_TIMEOUT = Duration.ofSeconds(5);

    private record Question(UUID shopId, UUID customerId) {}

    private final CustomerErasingService erasing;
    private final Turns turns = new Turns(AT_ONCE, PER_SHOP, TURN_TIMEOUT);
    private final Map<Question, FutureTask<CustomerErasureResponse>> open = new ConcurrentHashMap<>();

    ErasurePreviews(CustomerErasingService erasing) {
        this.erasing = erasing;
    }

    /** @throws ApiException also with RATE_LIMITED if the shop asks about too many customers at once */
    public CustomerErasureResponse preview(SignedInUser me, UUID customerId) {
        var question = new Question(me.shopId(), customerId);
        var mine = new FutureTask<>(() -> count(me, customerId));
        FutureTask<CustomerErasureResponse> first = open.putIfAbsent(question, mine);
        if (first != null) {
            return answerOf(first);
        }
        try {
            mine.run();
        } finally {
            open.remove(question);
        }
        return answerOf(mine);
    }

    private CustomerErasureResponse count(SignedInUser me, UUID customerId) {
        try (var turn = turns.take(me.shopId())) {
            return erasing.preview(me, customerId);
        }
    }

    private static CustomerErasureResponse answerOf(FutureTask<CustomerErasureResponse> question) {
        try {
            return question.get();
        } catch (ExecutionException e) {
            throw e.getCause() instanceof ApiException refusal ? refusal : new IllegalStateException(e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException(ErrorCode.INTERNAL_ERROR);
        }
    }
}
