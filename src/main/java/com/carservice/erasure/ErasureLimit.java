package com.carservice.erasure;

import static java.util.stream.Collectors.groupingBy;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditHistory;
import com.carservice.audit.AuditSubject;
import com.carservice.audit.PastChange;
import com.carservice.erasure.Erasures.ErasedCustomer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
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
    private static final Set<AuditAction> NEW_CUSTOMER =
            Set.of(AuditAction.CUSTOMER_CHANGED, AuditAction.CUSTOMER_CORRECTED);

    /** @param retryAfter how long until it would work if nothing else changes */
    record Refusal(ErasureRefusal reason, Duration retryAfter) {}

    private record Earlier(Instant erasedAt, int weight) {}

    private final Erasures erasures;
    private final AuditHistory history;
    private final ErasureProperties settings;
    private final Clock clock;

    ErasureLimit(Erasures erasures, AuditHistory history, ErasureProperties settings, Clock clock) {
        this.erasures = erasures;
        this.history = history;
        this.settings = settings;
        this.clock = clock;
    }

    /**
     * Exact only if the caller has locked the shop, against other erasures, and the customer, against vehicles that are
     * given to them meanwhile.
     */
    Optional<Refusal> check(UUID shopId, UUID customerId) {
        Instant now = clock.instant();
        List<PastChange> changes = history.findChangesOf(
                AuditSubject.VEHICLE, NEW_CUSTOMER, "customerId", now.minus(DAY).minus(LATELY));
        Collection<Instant> gifts = giftsTo(customerId, changes, now);
        List<Earlier> earlier = erasures.findErasedCustomers(shopId, now.minus(DAY)).stream()
                .map(erased -> weigh(erased, changes))
                .toList();
        if (weightAt(now, gifts, earlier) <= settings.customersPerDay()) {
            return Optional.empty();
        }
        boolean tooMuchAlone = weightAt(now, gifts, List.of()) > settings.customersPerDay();
        return Optional.of(new Refusal(
                tooMuchAlone ? ErasureRefusal.VEHICLES_MOVED : ErasureRefusal.DAILY_LIMIT,
                Duration.between(now, whenItFits(gifts, earlier))));
    }

    private static Earlier weigh(ErasedCustomer erased, List<PastChange> changes) {
        return new Earlier(
                erased.erasedAt(),
                1 + giftsTo(erased.id(), changes, erased.erasedAt()).size());
    }

    /**
     * All that had one of these vehicles in the 30 days before count, not only the last one, or a detour over a third
     * customer would hide the others.
     *
     * @param changes in the order in which they happened
     * @return for each giver when they last gave a vehicle away
     */
    private static Collection<Instant> giftsTo(UUID customerId, List<PastChange> changes, Instant time) {
        String customer = customerId.toString();
        Map<UUID, List<PastChange>> byVehicle = changes.stream()
                .filter(change -> change.at().isAfter(time.minus(LATELY)))
                .collect(groupingBy(PastChange::subject));
        Map<String, Instant> gifts = new HashMap<>();
        byVehicle.values().stream()
                .filter(ofVehicle -> customer.equals(ofVehicle.getLast().after()))
                .flatMap(List::stream)
                .filter(change -> !customer.equals(change.before()))
                .forEach(change -> gifts.merge(giverIn(change), change.at(), ErasureLimit::later));
        return gifts.values();
    }

    private static String giverIn(PastChange change) {
        return Objects.requireNonNullElseGet(
                change.before(), () -> change.subject().toString());
    }

    private static Instant later(Instant one, Instant other) {
        return one.isAfter(other) ? one : other;
    }

    /** Of the new erasure and the ones before it, if it came at this time. */
    private static long weightAt(Instant time, Collection<Instant> gifts, List<Earlier> earlier) {
        long givers =
                gifts.stream().filter(gift -> gift.isAfter(time.minus(LATELY))).count();
        long before = earlier.stream()
                .filter(erasure -> erasure.erasedAt().isAfter(time.minus(DAY)))
                .mapToLong(Earlier::weight)
                .sum();
        return 1 + givers + before;
    }

    /** Whenever something stops counting it may fit. Once nothing counts any more, it does. */
    private Instant whenItFits(Collection<Instant> gifts, List<Earlier> earlier) {
        return Stream.concat(
                        gifts.stream().map(gift -> gift.plus(LATELY)),
                        earlier.stream().map(erasure -> erasure.erasedAt().plus(DAY)))
                .sorted()
                .filter(time -> weightAt(time, gifts, earlier) <= settings.customersPerDay())
                .findFirst()
                .orElseThrow();
    }
}
