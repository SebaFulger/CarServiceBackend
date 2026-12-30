package com.carservice.erasure;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.erasure.Erasures.ErasedCustomer;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;

/**
 * How many customers a shop can erase in a day (ADR 0011). An erasure takes all vehicles of its customer, so whoever has
 * given them the vehicles of others lately would erase those in one go. That is why it counts as one, plus one for each
 * giver: another customer who had one of these vehicles, or a vehicle that had no customer.
 *
 * <p>Only the log knows all of this. A vehicle that was deleted goes too and is hidden from queries, and of a customer who
 * was erased an hour ago nothing else is left.
 */
@Component
class ErasureLimit {

    private static final Duration DAY = Duration.ofDays(1);
    private static final Duration LATELY = Duration.ofDays(30);

    /** @param retryAfter how long until it would work if nothing else changes */
    private record Refusal(ErasureRefusal reason, Duration retryAfter) {}

    private record Earlier(Instant erasedAt, int weight) {}

    private final Erasures erasures;
    private final GiverRepository givers;
    private final ErasureProperties settings;
    private final Clock clock;

    /**
     * Of erased customers. Nothing can change it any more, and finding it out afterwards takes a look at the whole month.
     * Without it, such as after a restart, that is done once.
     */
    private final Cache<UUID, Integer> weights =
            Caffeine.newBuilder().expireAfterWrite(DAY).maximumSize(10_000).build();

    ErasureLimit(Erasures erasures, GiverRepository givers, ErasureProperties settings, Clock clock) {
        this.erasures = erasures;
        this.givers = givers;
        this.settings = settings;
        this.clock = clock;
    }

    /**
     * Right before the erasure. The caller has locked the shop, against other erasures, and the customer, against vehicles
     * that are given to them meanwhile.
     *
     * @throws ApiException with RATE_LIMITED and the time to wait
     */
    void require(UUID shopId, UUID customerId) {
        Instant now = clock.instant();
        List<Instant> gifts = findGifts(customerId, now);
        refuse(shopId, gifts, now).ifPresent(refusal -> {
            throw ApiException.tryAgainAfter(ErrorCode.RATE_LIMITED, refusal.retryAfter());
        });
        weights.put(customerId, 1 + gifts.size());
    }

    /** Without locks, so only what it would be if nothing else happened. */
    Optional<ErasureRefusal> preview(UUID shopId, UUID customerId) {
        Instant now = clock.instant();
        return refuse(shopId, findGifts(customerId, now), now).map(Refusal::reason);
    }

    /** As many as the limit are too much whatever the others did, so older ones change neither the answer nor the wait. */
    private List<Instant> findGifts(UUID customerId, Instant now) {
        return givers.findLastGifts(customerId, now.minus(LATELY), Limit.of(settings.customersPerDay()));
    }

    private Optional<Refusal> refuse(UUID shopId, List<Instant> gifts, Instant now) {
        List<Earlier> earlier = erasures.findErasedCustomers(shopId, now.minus(DAY)).stream()
                .map(this::weigh)
                .toList();
        if (weightAt(now, gifts, earlier) <= settings.customersPerDay()) {
            return Optional.empty();
        }
        boolean tooMuchAlone = weightAt(now, gifts, List.of()) > settings.customersPerDay();
        return Optional.of(new Refusal(
                tooMuchAlone ? ErasureRefusal.VEHICLES_MOVED : ErasureRefusal.DAILY_LIMIT,
                Duration.between(now, whenItFits(gifts, earlier))));
    }

    private Earlier weigh(ErasedCustomer erased) {
        return new Earlier(
                erased.erasedAt(),
                weights.get(
                        erased.id(),
                        id -> 1 + givers.countGiversTo(id, erased.erasedAt().minus(LATELY))));
    }

    /** Of the new erasure and the ones before it, if it came at this time. */
    private static long weightAt(Instant time, List<Instant> gifts, List<Earlier> earlier) {
        long givers =
                gifts.stream().filter(gift -> gift.isAfter(time.minus(LATELY))).count();
        long before = earlier.stream()
                .filter(erasure -> erasure.erasedAt().isAfter(time.minus(DAY)))
                .mapToLong(Earlier::weight)
                .sum();
        return 1 + givers + before;
    }

    /** Whenever something stops counting it may fit. Once nothing counts any more, it does. */
    private Instant whenItFits(List<Instant> gifts, List<Earlier> earlier) {
        return Stream.concat(
                        gifts.stream().map(gift -> gift.plus(LATELY)),
                        earlier.stream().map(erasure -> erasure.erasedAt().plus(DAY)))
                .sorted()
                .filter(time -> weightAt(time, gifts, earlier) <= settings.customersPerDay())
                .findFirst()
                .orElseThrow();
    }
}
