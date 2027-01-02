package com.carservice.appointment;

import com.carservice.user.UserCannotBeBooked;
import com.carservice.user.UserLostAccess;
import com.carservice.vehicle.PastWorkReassigned;
import com.carservice.vehicle.VehicleDeleted;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;

/** What else in the shop changes the calendar. Always part of the transaction that has caused it. */
@Component
class CalendarChanges {

    /** Of one vehicle. Nobody has that many ahead. */
    private static final Limit MOST_TO_ANNOUNCE = Limit.of(100);

    private final AppointmentRepository appointments;
    private final TimeOffRepository timeOff;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    CalendarChanges(
            AppointmentRepository appointments,
            TimeOffRepository timeOff,
            ApplicationEventPublisher events,
            Clock clock) {
        this.appointments = appointments;
        this.timeOff = timeOff;
        this.events = events;
        this.clock = clock;
    }

    @EventListener
    void giveUpMechanic(UserLostAccess event) {
        giveUpMechanic(event.userId());
    }

    @EventListener
    void giveUpMechanic(UserCannotBeBooked event) {
        giveUpMechanic(event.userId());
    }

    /** Somebody else has to do what they had ahead of them. What is over still says who it was. */
    private void giveUpMechanic(UUID userId) {
        appointments.takeFutureOnesFrom(userId, clock.instant());
        timeOff.deleteAllOf(userId);
    }

    /** As its jobs do. A name that was kept for want of a customer must not outlive it. */
    @EventListener
    void deleteAllOf(VehicleDeleted event) {
        appointments.forgetContactsOfVehicle(event.vehicleId());
        appointments.deleteAllOfVehicle(event.vehicleId());
    }

    /**
     * Whoever was noted by mistake must not be called about it, and erasing them must not take it along. After a sale nothing
     * changes: the appointment stays with whoever made it.
     */
    @EventListener
    void nameTheRightCustomer(PastWorkReassigned event) {
        Instant now = clock.instant();
        List<UUID> coming = appointments.findComing(event.vehicleId(), event.from(), now, MOST_TO_ANNOUNCE);
        appointments.replaceCustomer(event.vehicleId(), event.from(), event.to(), now);
        coming.forEach(id -> events.publishEvent(new AppointmentSaved(event.by().shopId(), id)));
    }
}
