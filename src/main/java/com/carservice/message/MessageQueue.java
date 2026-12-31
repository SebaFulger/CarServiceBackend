package com.carservice.message;

import com.carservice.tenancy.TenantScope;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;

/** Looks into the messages of all shops at once: what is due, and for how long. Only ids and times come from here. */
@Component
class MessageQueue {

    /** Some for one run. The next one follows a few seconds later. */
    private static final Limit AT_ONCE = Limit.of(100);

    private final CustomerMessageRepository messages;
    private final SendingHours hours;
    private final Clock clock;

    MessageQueue(CustomerMessageRepository messages, SendingHours hours, Clock clock) {
        this.messages = messages;
        this.hours = hours;
        this.clock = clock;
    }

    /** The one that has waited longest comes first. */
    List<DueMessage> findDue() {
        return TenantScope.inSystem(() -> messages.findDue(clock.instant(), AT_ONCE));
    }

    /**
     * For the oldest message that may leave now, how long it could have left already. Asked from outside and not noted by
     * the job, so that it goes on rising if the job stops.
     */
    Duration oldestCouldHaveLeft() {
        Instant now = clock.instant();
        return TenantScope.inSystem(() -> messages.findOldestWaiting(now)).stream()
                .filter(waiting -> hours.allow(now, waiting.zone(), waiting.kind()))
                .map(waiting -> Duration.between(since(waiting, now), now))
                .max(Duration::compareTo)
                .orElse(Duration.ZERO);
    }

    /** Nothing could leave before the hours of this day began. */
    private Instant since(WaitingSince waiting, Instant now) {
        Instant today = now.atZone(waiting.zone())
                .toLocalDate()
                .atStartOfDay(waiting.zone())
                .toInstant();
        Instant from = waiting.oldest().isAfter(today) ? waiting.oldest() : today;
        return hours.firstFrom(from, waiting.zone(), waiting.kind());
    }
}
