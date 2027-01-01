package com.carservice.message;

import com.carservice.feature.Feature;
import com.carservice.feature.FeatureSwitches;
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

    /** Of one SMS. */
    private static final int MOST_PARTS = 2;

    private final CustomerMessageRepository messages;
    private final SendingHours hours;
    private final MessageProperties limits;
    private final FeatureSwitches switches;
    private final Clock clock;

    /** With more shops than there is room for in one run, the next run goes on behind this one. */
    private UUID servedLast = new UUID(0, 0);

    MessageQueue(
            CustomerMessageRepository messages,
            SendingHours hours,
            MessageProperties limits,
            FeatureSwitches switches,
            Clock clock) {
        this.messages = messages;
        this.hours = hours;
        this.limits = limits;
        this.switches = switches;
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

    /** So that a mistake of ours, or many shops that mean harm, cost no more than that. */
    SmsRoom smsRoom() {
        Instant now = clock.instant();
        Instant since = now.minus(A_DAY);
        int left = limits.smsPerDay() - smsPartsSince(since);
        int missing = MOST_PARTS - left;
        if (missing <= 0) {
            return new SmsRoom(left, now);
        }
        // Each has one part at least, so these are enough, unless the limit itself leaves no room.
        List<SentSms> oldest = TenantScope.inSystem(
                () -> messages.findSentSms(since, since.minus(ReminderWindow.LONGEST_WAIT), Limit.of(missing)));
        int freed = 0;
        for (SentSms sms : oldest) {
            freed += sms.parts();
            if (freed >= missing) {
                return new SmsRoom(left, sms.at().plus(A_DAY).plusSeconds(1));
            }
        }
        return new SmsRoom(left, now.plus(A_DAY));
    }

    /** How much of the limit of all shops is used, from 0 to 1. More than that if it was lowered. */
    double smsShareOfDay() {
        return limits.smsPerDay() == 0
                ? 0
                : (double) smsPartsSince(clock.instant().minus(A_DAY)) / limits.smsPerDay();
    }

    private int smsPartsSince(Instant since) {
        return Math.toIntExact(
                TenantScope.inSystem(() -> messages.countParts(since, since.minus(ReminderWindow.LONGEST_WAIT))));
    }

    /**
     * For the oldest message that may leave now, how long it could have left already. Asked from outside and not noted by
     * the job, so that it goes on rising if the job stops. While messages are switched off none could leave.
     */
    Duration oldestCouldHaveLeft() {
        if (!switches.isOn(Feature.CUSTOMER_MESSAGES)) {
            return Duration.ZERO;
        }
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
