package com.carservice.appointment;

import com.carservice.common.PhoneFormat;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

record UpdateAppointmentRequest(
        @NotNull LocalDate day,
        @NotNull LocalTime startTime,
        @NotNull LocalTime endTime,
        @NotNull AppointmentStatus status,
        UUID mechanicId,
        UUID vehicleId,
        @Size(max = 120) String contactName,
        @Pattern(regexp = PhoneFormat.REGEX) String contactPhone,
        @Size(max = 500) String notes,
        @NotNull Integer version) {

    /** Without the customer and the job, which follow from what is there. */
    AppointmentDetails details() {
        return new AppointmentDetails(
                day, startTime, endTime, status, mechanicId, vehicleId, null, contactName, contactPhone, notes, null);
    }
}
