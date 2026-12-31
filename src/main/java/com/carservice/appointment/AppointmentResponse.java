package com.carservice.appointment;

import com.carservice.customer.CustomerSummary;
import com.carservice.user.MechanicSummary;
import com.carservice.vehicle.VehicleSummary;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record AppointmentResponse(
        UUID id,
        LocalDate day,
        LocalTime startTime,
        LocalTime endTime,
        AppointmentStatus status,
        @Nullable MechanicSummary mechanic,
        @Nullable VehicleSummary vehicle,
        @Nullable CustomerSummary customer,
        @Nullable String contactName,
        @Nullable String contactPhone,
        @Nullable String notes,
        @Nullable UUID serviceRecordId,
        Instant createdAt,
        Instant updatedAt,
        int version) {

    static AppointmentResponse from(AppointmentRow row, ZoneId zone) {
        AppointmentDetails details = row.appointment().details(zone);
        return new AppointmentResponse(
                row.appointment().getId(),
                details.day(),
                details.startTime(),
                details.endTime(),
                details.status(),
                row.mechanic() == null ? null : MechanicSummary.from(row.mechanic()),
                row.vehicle() == null ? null : VehicleSummary.from(row.vehicle()),
                row.customer() == null ? null : CustomerSummary.from(row.customer()),
                details.contactName(),
                details.contactPhone(),
                details.notes(),
                details.serviceRecordId(),
                row.appointment().getCreatedAt(),
                row.appointment().getUpdatedAt(),
                row.appointment().getVersion());
    }
}
