package com.carservice.push;

import com.carservice.appointment.VisitPlanned;
import com.carservice.servicerecord.WorkAssigned;
import java.time.Duration;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Tells colleagues what somebody else has just given them or taken from them. After the transaction, so that nobody hears of
 * what was not saved.
 */
@Component
class NewsForColleagues {

    /** A phone that was off for longer has it in its lists by then. */
    private static final Duration A_DAY = Duration.ofDays(1);

    private final Notifier notifier;

    NewsForColleagues(Notifier notifier) {
        this.notifier = notifier;
    }

    @TransactionalEventListener
    void tell(WorkAssigned event) {
        notifier.whenItIsItsTurn(
                event.shopId(),
                () -> notifier.tell(
                        event.shopId(),
                        event.mechanicId(),
                        PushText.NEW_WORK,
                        "/service-records/" + event.serviceRecordId(),
                        A_DAY));
    }

    @TransactionalEventListener
    void tell(VisitPlanned event) {
        notifier.whenItIsItsTurn(event.shopId(), () -> {
            if (event.isForSomebodyElse()) {
                tell(event, event.mechanicNow(), PushText.NEW_APPOINTMENT);
            }
            tell(event, event.mechanicBefore(), PushText.APPOINTMENT_CHANGED);
        });
    }

    private void tell(VisitPlanned event, UUID mechanic, PushText sentence) {
        if (mechanic != null && !mechanic.equals(event.by())) {
            notifier.tell(event.shopId(), mechanic, sentence, "/appointments/" + event.appointmentId(), A_DAY);
        }
    }
}
