package com.carservice.maintenance;

import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;

/**
 * What a job tells about the maintenance of its vehicle.
 *
 * @param jobTemplateIds which types of work it is
 */
public record WorkOnVehicle(
        UUID vehicleId,
        UUID serviceRecordId,
        Set<UUID> jobTemplateIds,
        boolean finished,
        LocalDate day,
        int mileageKm) {}
