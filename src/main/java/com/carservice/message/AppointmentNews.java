package com.carservice.message;

import com.carservice.appointment.AnnouncedVisit;
import com.carservice.appointment.AppointmentStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * What a customer does not know yet about their appointment, compared with what they were told last. So an appointment that
 * was moved three times brings one message, and one that nobody has announced is cancelled in silence.
 *
 * @param startsAt the time to name. Of a cancelled one it is the time they count on
 * @param countsOn the time they count on afterwards, or null for none
 */
record AppointmentNews(
        MessageText text, Instant startsAt, @Nullable Instant countsOn) {

    /** @param leaves when the customer would hear of it. A time that has come by then is no news any more */
    static Optional<AppointmentNews> of(AnnouncedVisit visit, Instant leaves) {
        Instant announced = visit.announcedStartsAt();
        if (visit.status() == AppointmentStatus.CANCELLED && announced != null && announced.isAfter(leaves)) {
            return Optional.of(new AppointmentNews(MessageText.APPOINTMENT_CANCELLED, announced, null));
        }
        if (visit.status() != AppointmentStatus.CONFIRMED
                || !visit.startsAt().isAfter(leaves)
                || visit.startsAt().equals(announced)) {
            return Optional.empty();
        }
        MessageText text = announced == null ? MessageText.APPOINTMENT_CONFIRMED : MessageText.APPOINTMENT_MOVED;
        return Optional.of(new AppointmentNews(text, visit.startsAt(), visit.startsAt()));
    }

    /** @param today on which they are reminded: the day before, or the day itself */
    static AppointmentNews reminder(Instant startsAt, LocalDate today, ZoneId zone) {
        boolean tomorrow = LocalDate.ofInstant(startsAt, zone).equals(today.plusDays(1));
        return new AppointmentNews(
                tomorrow ? MessageText.APPOINTMENT_TOMORROW : MessageText.APPOINTMENT_CONFIRMED, startsAt, startsAt);
    }

    boolean isCancellation() {
        return text == MessageText.APPOINTMENT_CANCELLED;
    }
}
