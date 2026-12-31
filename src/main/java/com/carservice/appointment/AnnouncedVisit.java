package com.carservice.appointment;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * An appointment as its customer has to know it.
 *
 * @param vehicleId null while nobody knows the car, and then there is nobody to write to either
 * @param announcedStartsAt the time the customer was told last, or null if they were told nothing that still counts
 */
public record AnnouncedVisit(
        UUID id,
        AppointmentStatus status,
        @Nullable UUID vehicleId,
        @Nullable UUID customerId,
        Instant startsAt,
        @Nullable Instant announcedStartsAt) {}
