package com.carservice.erasure;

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
    record Refusal(ErasureRefusal reason, Duration retryAfter) {}

    private record Earlier(Instant erasedAt, int weight) {}

    private final Erasures erasures;
    private final GiverRepository givers;
    private final ErasureProperties settings;
    private final Clock clock;

    /** Of erased customers. Finding out takes a look at the whole month, and nothing can change it any more. */
    private final Cache<UUID, Integer> weights =
            Caffeine.newBuilder().expireAfterWrite(DAY).maximumSize(10_000).build();

    ErasureLimit(Erasures erasures, GiverRepository givers, ErasureProperties settings, Clock clock) {
        this.erasures = erasures;
        this.givers = givers;
        this.settings = settings;
        this.clock = clock;
    }

    /**
     * Exact only if the caller has locked the shop, against other erasures, and the customer, against vehicles that are
     * given to them meanwhile.
     */
    Optional<Refusal> check(UUID shopId, UUID customerId) {
        Instant now = clock.instant();
        // As many as this are too much whatever the others did, so older gifts change neither the answer nor the wait.
        List<Instant> gifts = givers.findLastGifts(customerId, now.minus(LATELY), Limit.of(settings.customersPerDay()));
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
