package com.carservice.servicerecord;

import com.carservice.common.error.ApiException;
import com.carservice.vehicle.Vehicle;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Whether a mileage fits (ADR 0014). It is compared only with its neighbours, so after a new odometer the comparison
 * starts anew by itself. Only an owner can insist on something else. The caller has locked the vehicle, so two jobs at
 * once see each other.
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
        boolean conflict = newest ? vehicle.wouldLoseKilometres(work.mileageKm()) : !fitsBetween(vehicle, id, work);
        if (conflict && overrideReason == null) {
            throw ApiException.mileageConflict();
        }
        if (newest) {
            vehicle.updateMileage(work.mileageKm());
        }
        return conflict ? overrideReason : null;
    }

    /** If the later neighbour has less, the odometer was replaced in between, and the work may belong to either. */
    private boolean fitsBetween(Vehicle vehicle, @Nullable UUID id, WorkDetails work) {
        int least = records.findMileageBefore(vehicle.getId(), work.serviceDate(), id)
                .orElse(0);
        int most = records.findMileageAfter(vehicle.getId(), work.serviceDate(), id)
                .orElse(Integer.MAX_VALUE);
        boolean notLess = work.mileageKm() >= least;
        boolean notMore = work.mileageKm() <= most;
        return least <= most ? notLess && notMore : notLess || notMore;
    }
}
