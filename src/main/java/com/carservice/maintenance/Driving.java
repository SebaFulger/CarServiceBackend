package com.carservice.maintenance;

import java.time.LocalDate;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * How far a vehicle goes, as its jobs tell (ADR 0022).
 *
 * @param newOdometerOn the first day of the odometer it has now, null if that is the only one we know
 * @param newest null for a vehicle without jobs
 * @param kilometres driven in {@code days}. Both are zero if the jobs say too little to go by
 */
public record Driving(
        @Nullable LocalDate newOdometerOn, @Nullable Reading newest, int kilometres, int days) {

    /** As long as the longest interval. A vehicle that hardly moves would otherwise get a day in another millennium. */
    private static final int MOST_YEARS_AHEAD = 20;

    /** On which day the vehicle reaches a mileage, if it goes on like this. Empty if nobody can know. */
    Optional<LocalDate> dayOf(int mileageKm, Reading lastDone) {
        Reading from = newest == null || lastDone.day().isAfter(newest.day()) ? lastDone : newest;
        if (!hasTheOdometerOf(lastDone, from.mileageKm())) {
            return Optional.empty();
        }
        if (from.mileageKm() >= mileageKm) {
            return Optional.of(from.day());
        }
        if (kilometres == 0) {
            return Optional.empty();
        }
        long wait = Math.ceilDiv((long) (mileageKm - from.mileageKm()) * days, kilometres);
        LocalDate day = from.day().plusDays(wait);
        return day.isAfter(from.day().plusYears(MOST_YEARS_AHEAD)) ? Optional.empty() : Optional.of(day);
    }

    /** Kilometres of an old odometer cannot be compared with those of a new one. */
    boolean hasTheOdometerOf(Reading lastDone, int mileageKm) {
        boolean before = newOdometerOn != null && lastDone.day().isBefore(newOdometerOn);
        return !before && lastDone.mileageKm() <= mileageKm;
    }
}
