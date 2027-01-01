package com.carservice.servicerecord;

import com.carservice.maintenance.Driving;
import com.carservice.maintenance.Reading;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

/** How far a vehicle goes, from the mileages of its jobs (ADR 0022). */
final class DrivingHistory {

    private static final int MONTHS = 24;

    /** Less says more about one journey than about a habit. */
    private static final int FEWEST_DAYS = 90;

    /** More is a slip, or a taxi. */
    private static final int MOST_KILOMETRES_A_DAY = 300;

    private DrivingHistory() {}

    /** @param newestFirst of one vehicle, whether finished or not: the mileage was read in any case */
    static Driving of(List<Reading> newestFirst) {
        if (newestFirst.isEmpty()) {
            return new Driving(null, null, 0, 0);
        }
        Reading newest = newestFirst.getFirst();
        List<Reading> ofThisOdometer = newestFirst.subList(0, untilTheOdometerWasReplaced(newestFirst));
        LocalDate newOdometerOn = ofThisOdometer.size() < newestFirst.size()
                ? ofThisOdometer.getLast().day()
                : null;
        LocalDate firstDay = newest.day().minusMonths(MONTHS);
        Reading oldest = ofThisOdometer.stream()
                .filter(reading -> !reading.day().isBefore(firstDay))
                .toList()
                .getLast();
        int days = Math.toIntExact(ChronoUnit.DAYS.between(oldest.day(), newest.day()));
        if (days < FEWEST_DAYS) {
            return new Driving(newOdometerOn, newest, 0, 0);
        }
        int kilometres = Math.min(newest.mileageKm() - oldest.mileageKm(), days * MOST_KILOMETRES_A_DAY);
        return new Driving(newOdometerOn, newest, kilometres, days);
    }

    /** A mileage only goes down when an owner insists on a new odometer (ADR 0014). */
    private static int untilTheOdometerWasReplaced(List<Reading> newestFirst) {
        int count = 1;
        while (count < newestFirst.size()
                && newestFirst.get(count).mileageKm()
                        <= newestFirst.get(count - 1).mileageKm()) {
            count++;
        }
        return count;
    }
}
