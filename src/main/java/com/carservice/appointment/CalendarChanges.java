package com.carservice.appointment;

import com.carservice.user.UserLostAccess;
import com.carservice.vehicle.PastWorkReassigned;
import com.carservice.vehicle.VehicleDeleted;
import java.time.Clock;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** What else in the shop changes the calendar. Always part of the transaction that has caused it. */
@Component
class CalendarChanges {

    private final AppointmentRepository appointments;
    private final TimeOffRepository timeOff;
    private final Clock clock;

    CalendarChanges(AppointmentRepository appointments, TimeOffRepository timeOff, Clock clock) {
        this.appointments = appointments;
        this.timeOff = timeOff;
        this.clock = clock;
    }

    /** Somebody else has to do what they had ahead of them. What is over still says who it was. */
    @EventListener
    void giveUpMechanic(UserLostAccess event) {
        appointments.takeFutureOnesFrom(event.userId(), clock.instant());
        timeOff.deleteAllOf(event.userId());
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
        appointments.replaceCustomer(event.vehicleId(), event.from(), event.to(), clock.instant());
    }
}
