package com.carservice.appointment;

import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Published when somebody has changed what a mechanic has to do: an appointment is made, moved, cancelled, for another car or
 * for somebody else. Not for a note or a phone, and not for one that is over (ADR 0023).
 *
 * @param by whoever did it, and knows
 * @param mechanicBefore null if nobody had it, or it was cancelled
 * @param mechanicNow the same for now. If both are the same, it is another day, time or car
 */
public record VisitPlanned(
        UUID shopId,
        UUID appointmentId,
        UUID by,
        @Nullable UUID mechanicBefore,
        @Nullable UUID mechanicNow) {

    /** Also if nobody has it any more. */
    public boolean hasChangedHands() {
        return !Objects.equals(mechanicBefore, mechanicNow);
    }
}
