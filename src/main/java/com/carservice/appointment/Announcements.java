package com.carservice.appointment;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** What the customers know about their appointments. Whoever writes to them keeps it up to date. */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class Announcements {

    private final AppointmentRepository appointments;

    Announcements(AppointmentRepository appointments) {
        this.appointments = appointments;
    }

    public Optional<AnnouncedVisit> find(UUID appointmentId) {
        return appointments.findAnnounced(appointmentId);
    }

    /** Holds off whoever changes the appointment until this transaction is over. */
    public Optional<AnnouncedVisit> findAndLock(UUID appointmentId) {
        return appointments.findAndLock(appointmentId).map(Appointment::announced);
    }

    /**
     * The version stays: a colleague who has the appointment open must not be refused because of a message.
     *
     * @param startsAt null if they do not count on any time now
     */
    public void note(UUID appointmentId, @Nullable Instant startsAt) {
        appointments.setAnnounced(appointmentId, startsAt);
    }
}
