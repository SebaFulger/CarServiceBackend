package com.carservice.message;

import java.time.Duration;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

/**
 * When a customer is reminded of something that is due (ADR 0023). A window and not a day, so that a server that was down
 * catches up, and with a gap between the two of a paper, so that a day entered late does not bring both at once.
 *
 * @param occasion names this reminder, see {@link Topic}
 * @param lastDay after which it is too late for it
 */
record ReminderWindow(String occasion, LocalDate lastDay) {

    /** The longest that a paper is looked ahead for. */
    static final int PAPER_DAYS_AHEAD = 30;

    private static final int FIRST_ENDS = 15;
    private static final int SECOND = 7;

    static final int WORK_DAYS_AHEAD = 14;
    static final int WORK_DAYS_OVERDUE = 30;

    /**
     * The longest that a message can wait from the day it is planned: the whole time for reminding of work, and a day more
     * for the clocks. It bounds each search for what has left, because there is an index for when a message was planned.
     */
    static final Duration LONGEST_WAIT = Duration.ofDays(WORK_DAYS_AHEAD + WORK_DAYS_OVERDUE + 2);

    /** The first day on which something that is due matters to a reminder today. */
    static LocalDate from(MessageKind kind, LocalDate today) {
        return kind == MessageKind.MAINTENANCE ? today.minusDays(WORK_DAYS_OVERDUE) : today;
    }

    static LocalDate to(MessageKind kind, LocalDate today) {
        return today.plusDays(kind == MessageKind.MAINTENANCE ? WORK_DAYS_AHEAD : PAPER_DAYS_AHEAD);
    }

    /** Empty if this is not the time to say so. */
    static Optional<ReminderWindow> of(DueItem item, LocalDate today) {
        MessageKind kind = item.topic().kind();
        if (item.dueOn().isBefore(from(kind, today)) || item.dueOn().isAfter(to(kind, today))) {
            return Optional.empty();
        }
        if (kind == MessageKind.MAINTENANCE) {
            return Optional.of(
                    new ReminderWindow(item.topic().occasion(), item.dueOn().plusDays(WORK_DAYS_OVERDUE)));
        }
        long daysLeft = ChronoUnit.DAYS.between(today, item.dueOn());
        if (daysLeft >= FIRST_ENDS) {
            return Optional.of(new ReminderWindow(
                    item.topic().occasion(PAPER_DAYS_AHEAD), item.dueOn().minusDays(FIRST_ENDS)));
        }
        return daysLeft <= SECOND
                ? Optional.of(new ReminderWindow(item.topic().occasion(SECOND), item.dueOn()))
                : Optional.empty();
    }
}
