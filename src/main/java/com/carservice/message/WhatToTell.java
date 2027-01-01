package com.carservice.message;

import com.carservice.appointment.AnnouncedVisit;
import com.carservice.shop.Shop;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * What a customer would be told as things are now, and when. Everybody asks here: whoever plans a message, whoever changes an
 * appointment, and the outbox once more before anything leaves. Empty means that nothing would be said, so somebody has to
 * call if the customer needs to know. Whether and how the customer can be written to is not decided here.
 */
@Component
class WhatToTell {

    private static final Duration BETWEEN_TWO_ABOUT_ONE_WORK = Duration.ofDays(60);
    private static final Duration TIME_TO_CORRECT = Duration.ofMinutes(5);
    private static final Duration LONGEST_WAIT = Duration.ofDays(2);

    private final SendingHours hours;

    WhatToTell(SendingHours hours) {
        this.hours = hours;
    }

    /** @param history without the message that is asked about, if there is one already */
    Optional<PlannedMessage> remindOf(DueItem item, TellingHistory history, Shop shop, Instant now) {
        ReminderWindow window = ReminderWindow.of(item, LocalDate.ofInstant(now, shop.getTimeZone()))
                .orElse(null);
        if (window == null
                || history.has(item.topic(), window.occasion())
                || history.wasCalledAbout(item.topic())
                || history.heardOfWorkSince(item.topic(), now.minus(BETWEEN_TWO_ABOUT_ONE_WORK))) {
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
        Instant dayBefore = startOf(day.minusDays(1), shop);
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

    /** When a notice of a change that is saved now would leave. People have some minutes to correct themselves. */
    Instant noticeLeavesAt(Shop shop, Instant now) {
        return hours.firstFrom(now.plus(TIME_TO_CORRECT), shop.getTimeZone(), MessageKind.APPOINTMENT);
    }

    /**
     * Empty as well if it would leave only once the time that it names has come: the customer would stand at the door by then.
     *
     * @param leaves when it would leave, or the one that waits already
     */
    Optional<PlannedMessage> announce(AnnouncedVisit visit, Shop shop, Instant leaves, Instant now) {
        if (visit.customerId() == null || visit.vehicleId() == null) {
            return Optional.empty();
        }
        Instant longest = now.plus(LONGEST_WAIT);
        return AppointmentNews.of(visit, leaves)
                .map(news -> new PlannedMessage(
                        visit.customerId(),
                        visit.vehicleId(),
                        MessageKind.APPOINTMENT,
                        visit.id(),
                        now.toString(),
                        LocalDate.ofInstant(news.startsAt(), shop.getTimeZone()),
                        leaves,
                        news.startsAt().isBefore(longest) ? news.startsAt() : longest));
    }

    private static Instant startOf(LocalDate day, Shop shop) {
        return day.atStartOfDay(shop.getTimeZone()).toInstant();
    }
}
