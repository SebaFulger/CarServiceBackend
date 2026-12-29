package com.carservice.servicerecord;

import com.carservice.common.error.ApiException;
import com.carservice.vehicle.Vehicle;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * The mileage of a vehicle follows the days, and the newest work says what it is now (ADR 0014). Only an owner can insist
 * on something else, such as a new odometer. The caller has locked the vehicle, so two jobs at once see each other.
 */
@Component
class MileageRule {

    private final ServiceRecordRepository records;

    MileageRule(ServiceRecordRepository records) {
        this.records = records;
    }

    /**
     * Checks work before it is saved, and gives its mileage to the vehicle if no other work is newer.
     *
     * @param id of the work, null if it is new
     * @param overrideReason what an owner says about a mileage that does not fit, if anything
     * @return the reason if it was needed, otherwise null
     * @throws ApiException with MILEAGE_CONFLICT if it was needed and there is none
     */
    @Nullable
    String apply(Vehicle vehicle, @Nullable UUID id, WorkDetails work, @Nullable String overrideReason) {
        boolean newest = !records.existsAfter(vehicle.getId(), work.serviceDate(), id);
        boolean conflict = newest && vehicle.wouldLoseKilometres(work.mileageKm())
                || records.existsOutOfOrder(vehicle.getId(), work.serviceDate(), work.mileageKm(), id);
        if (conflict && overrideReason == null) {
            throw ApiException.mileageConflict();
        }
        if (newest) {
            vehicle.updateMileage(work.mileageKm());
        }
        return conflict ? overrideReason : null;
    }
}
