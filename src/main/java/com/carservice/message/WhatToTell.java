package com.carservice.message;

import com.carservice.appointment.AnnouncedVisit;
import com.carservice.shop.Shop;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * What a customer would be told as things are now, and when. Everybody asks here: whoever plans a message, whoever changes an
 * appointment, and the outbox once more before anything leaves. Empty means that nothing would be said, so somebody has to
 * call if the customer needs to know. Whether and how the customer can be written to is not decided here.
 */
@Component
class WhatToTell {

    private static final Duration TIME_TO_CORRECT = Duration.ofMinutes(5);
    private static final Duration LONGEST_WAIT = Duration.ofDays(2);

    private final SendingHours hours;

    WhatToTell(SendingHours hours) {
        this.hours = hours;
    }

    /** @param history without the message that is asked about, if there is one already */
    Optional<PlannedMessage> remindOf(DueItem item, TellingHistory history, Shop shop, Instant now) {
        LocalDate today = LocalDate.ofInstant(now, shop.getTimeZone());
        ReminderWindow window = ReminderWindow.of(item, today).orElse(null);
        if (window == null
                || history.has(item.topic(), window.occasion())
                || history.wasCalledAbout(item.topic())
                || history.heardOfWorkLately(item.topic(), today, shop.getTimeZone())) {
            return Optional.empty();
        }
        Instant leaves = hours.firstFrom(now, shop.getTimeZone(), item.topic().kind());
        Instant tooLate = startOf(window.lastDay().plusDays(1), shop);
        return leaves.isBefore(tooLate)
                ? Optional.of(PlannedMessage.about(item.topic(), window.occasion(), item.dueOn(), leaves, tooLate))
                : Optional.empty();
    }

    /**
     * Unless the customer has heard of it on the day before, or on the day itself.
     *
     * @param told without the message that is asked about, if there is one already
     */
    Optional<PlannedMessage> remindOf(ComingVisit visit, List<VisitMessage> told, Shop shop, Instant now) {
        Instant leaves = hours.firstFrom(now, shop.getTimeZone(), MessageKind.APPOINTMENT_REMINDER);
        LocalDate day = LocalDate.ofInstant(visit.startsAt(), shop.getTimeZone());
        Instant dayBefore = remindedFrom(visit.startsAt(), shop);
        boolean knows = told.stream()
                .anyMatch(message -> message.appointmentId().equals(visit.appointmentId())
                        && !message.at().isBefore(dayBefore));
        return knows || !leaves.isBefore(visit.startsAt())
                ? Optional.empty()
                : Optional.of(new PlannedMessage(
                        visit.customerId(),
                        visit.vehicleId(),
                        MessageKind.APPOINTMENT_REMINDER,
                        visit.appointmentId(),
                        visit.startsAt().toString(),
                        day,
                        leaves,
                        visit.startsAt()));
    }

    /** The first moment at which a customer is reminded of an appointment: when the day before begins. */
    static Instant remindedFrom(Instant startsAt, Shop shop) {
        return startOf(LocalDate.ofInstant(startsAt, shop.getTimeZone()).minusDays(1), shop);
    }

    /** The same the other way round: of every appointment before this moment its customer may be reminded now. */
    static Instant remindedUntil(Instant now, Shop shop) {
        return startOf(LocalDate.ofInstant(now, shop.getTimeZone()).plusDays(2), shop);
    }

    /**
     * The next reminder of something, if nothing changes until then. Asks for one day after the other what would be planned on
     * it.
     *
     * @param history with every message that is there already
     */
    Optional<PlannedMessage> nextReminderOf(DueItem item, TellingHistory history, Shop shop, Instant now) {
        LocalDate today = LocalDate.ofInstant(now, shop.getTimeZone());
        LocalDate first = item.dueOn().minusDays(ReminderWindow.PAPER_DAYS_AHEAD);
        LocalDate last = item.dueOn().plusDays(ReminderWindow.WORK_DAYS_OVERDUE);
        return Stream.iterate(first.isBefore(today) ? today : first, day -> !day.isAfter(last), day -> day.plusDays(1))
                .flatMap(day -> remindOf(item, history, shop, day.equals(today) ? now : startOf(day, shop)).stream())
                .findFirst();
    }

    /**
     * What the customer has to be told of their appointment as it is given. It leaves some minutes after the change, so that
     * people can correct themselves. Empty as well if it would leave only once the time that it names has come: the customer
     * would stand at the door by then.
     *
     * @param waiting the notice that is there already, or null. It is enough if it goes to the same customer about the same car
     *     and leaves in time
     */
    Optional<Notice> noticeOf(AnnouncedVisit visit, @Nullable CustomerMessage waiting, Shop shop, Instant now) {
        if (visit.customerId() == null || visit.vehicleId() == null) {
            return Optional.empty();
        }
        if (waiting != null) {
            Instant due = waiting.getDueAt().isBefore(now) ? now : waiting.getDueAt();
            Instant leaves = hours.firstFrom(due, shop.getTimeZone(), MessageKind.APPOINTMENT);
            Notice same = announce(visit, shop, leaves, now, true)
                    .filter(notice -> waiting.goesTo(notice.message()) && !waiting.isExpired(leaves))
                    .orElse(null);
            if (same != null) {
                return Optional.of(same);
            }
        }
        Instant leaves = hours.firstFrom(now.plus(TIME_TO_CORRECT), shop.getTimeZone(), MessageKind.APPOINTMENT);
        return announce(visit, shop, leaves, now, false);
    }

    private static Optional<Notice> announce(
            AnnouncedVisit visit, Shop shop, Instant leaves, Instant now, boolean waits) {
        Instant longest = now.plus(LONGEST_WAIT);
        return AppointmentNews.of(visit, leaves)
                .map(news -> new Notice(
                        news,
                        new PlannedMessage(
                                visit.customerId(),
                                visit.vehicleId(),
                                MessageKind.APPOINTMENT,
                                visit.id(),
                                now.toString(),
                                LocalDate.ofInstant(news.startsAt(), shop.getTimeZone()),
                                leaves,
                                news.startsAt().isBefore(longest) ? news.startsAt() : longest),
                        waits));
    }

    private static Instant startOf(LocalDate day, Shop shop) {
        return day.atStartOfDay(shop.getTimeZone()).toInstant();
    }
}
