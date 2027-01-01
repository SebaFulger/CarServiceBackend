package com.carservice.message;

import com.carservice.tenancy.TenantScope;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;

/** Looks into the messages of all shops at once: what is due, and for how long. Only ids, times and numbers come from here. */
@Component
class MessageQueue {

    /** Some for one run. The next one follows a few seconds later. */
    private static final Limit AT_ONCE = Limit.of(100);

    private static final int OF_ONE_SHOP = 5;

    private static final Duration A_DAY = Duration.ofDays(1);

    private final CustomerMessageRepository messages;
    private final SendingHours hours;
    private final MessageProperties limits;
    private final Clock clock;

    /** With more shops than there is room for in one run, the next run goes on behind this one. */
    private UUID servedLast = new UUID(0, 0);

    MessageQueue(CustomerMessageRepository messages, SendingHours hours, MessageProperties limits, Clock clock) {
        this.messages = messages;
        this.hours = hours;
        this.limits = limits;
        this.clock = clock;
    }

    /** Some of each shop, in turns. Only for the job, because whoever asks moves the turns on. */
    List<DueMessage> findDue() {
        List<DueMessage> due =
                TenantScope.inSystem(() -> messages.findDue(clock.instant(), servedLast, OF_ONE_SHOP, AT_ONCE));
        if (!due.isEmpty()) {
            servedLast = due.getLast().shopId();
        }
        return due;
    }

    /** How many parts of SMS all shops together may still send, so that a mistake of ours costs no more than that. */
    int smsPartsLeft() {
        Instant since = clock.instant().minus(A_DAY);
        long used = TenantScope.inSystem(() -> messages.countParts(since, since.minus(ReminderWindow.LONGEST_WAIT)));
        return Math.toIntExact(limits.smsPerDay() - used);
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
