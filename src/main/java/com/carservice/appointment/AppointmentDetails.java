package com.carservice.appointment;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** What people enter about an appointment, on the clock of the shop, and what follows from the vehicle and the job. */
record AppointmentDetails(
        LocalDate day,
        LocalTime startTime,
        LocalTime endTime,
        AppointmentStatus status,
        @Nullable UUID mechanicId,
        @Nullable UUID vehicleId,
        @Nullable UUID customerId,
        @Nullable String contactName,
        @Nullable String contactPhone,
        @Nullable String notes,
        @Nullable UUID serviceRecordId) {

    Slot slot(ZoneId zone) {
        return Slot.of(day, startTime, endTime, zone);
    }

    /** Whoever has to be there for it. */
    @Nullable
    UUID expectedMechanic() {
        return status == AppointmentStatus.CANCELLED ? null : mechanicId;
    }

    boolean isAtAnotherTimeOrForAnotherCar(AppointmentDetails other) {
        return !day.equals(other.day)
                || !startTime.equals(other.startTime)
                || !endTime.equals(other.endTime)
                || !Objects.equals(vehicleId, other.vehicleId);
    }

    /**
     * Nobody needs a name and a phone twice, so they go if there is a customer. A vehicle without one keeps them, or the
     * shop could not call whoever brought it.
     */
    AppointmentDetails withVehicle(UUID vehicle, @Nullable UUID customer) {
        boolean known = customer != null;
        return new AppointmentDetails(
                day,
                startTime,
                endTime,
                status,
                mechanicId,
                vehicle,
                customer,
                known ? null : contactName,
                known ? null : contactPhone,
                notes,
                serviceRecordId);
    }

    AppointmentDetails withContact(@Nullable String name, @Nullable String phone) {
        return new AppointmentDetails(
                day,
                startTime,
                endTime,
                status,
                mechanicId,
                vehicleId,
                customerId,
                name,
                phone,
                notes,
                serviceRecordId);
    }

    AppointmentDetails withJob(@Nullable UUID job, AppointmentStatus newStatus) {
        return new AppointmentDetails(
                day,
                startTime,
                endTime,
                newStatus,
                mechanicId,
                vehicleId,
                customerId,
                contactName,
                contactPhone,
                notes,
                job);
    }
}
