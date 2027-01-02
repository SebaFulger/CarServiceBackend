package com.carservice.maintenance;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** The days are counted by hand. */
class DrivingTest {

    private static final Reading NEWEST = reading("2026-07-01", 109_000);

    /** 49.7 km a day. */
    private static final Driving DRIVING = new Driving(null, NEWEST, 9_000, 181);

    @Test
    void reachesTenThousandKilometresMoreAfterTwoHundredAndTwoDays() {
        assertThat(DRIVING.dayOf(119_000, NEWEST)).contains(LocalDate.parse("2027-01-19"));
    }

    /** The work was done long before the newest reading, so less is left. */
    @Test
    void countsFromTheNewestReading() {
        assertThat(DRIVING.dayOf(110_000, reading("2026-01-01", 100_000))).contains(LocalDate.parse("2026-07-22"));
    }

    /** Another shop did it since then, and read the odometer. */
    @Test
    void countsFromTheWorkIfThatIsNewer() {
        assertThat(DRIVING.dayOf(122_000, reading("2026-09-01", 112_000))).contains(LocalDate.parse("2027-03-22"));
    }

    @Test
    void takesTheDayOnWhichItWasSeenPastTheKilometres() {
        assertThat(DRIVING.dayOf(109_000, reading("2026-01-01", 99_000))).contains(LocalDate.parse("2026-07-01"));
        assertThat(new Driving(null, NEWEST, 0, 0).dayOf(105_000, reading("2026-01-01", 95_000)))
                .as("which needs no habit")
                .contains(LocalDate.parse("2026-07-01"));
    }

    @Test
    void saysNothingIfTheJobsSayTooLittle() {
        assertThat(new Driving(null, NEWEST, 0, 0).dayOf(119_000, NEWEST)).isEmpty();
        assertThat(new Driving(null, null, 0, 0).dayOf(119_000, NEWEST)).isEmpty();
    }

    @Test
    void saysNothingAboutWorkFromBeforeANewOdometer() {
        var driving = new Driving(LocalDate.parse("2026-03-10"), reading("2026-07-01", 3_000), 2_995, 113);

        assertThat(driving.dayOf(210_000, reading("2026-03-01", 200_000))).isEmpty();
        assertThat(driving.dayOf(12_500, reading("2026-03-01", 2_500)))
                .as("although the numbers would fit")
                .isEmpty();
        assertThat(driving.dayOf(10_005, reading("2026-03-10", 5))).contains(LocalDate.parse("2027-03-23"));
    }

    /** One kilometre in 90 days would take a thousand years for the next oil change. */
    @Test
    void saysNothingAboutAVehicleThatHardlyMoves() {
        assertThat(new Driving(null, NEWEST, 1, 90).dayOf(119_000, NEWEST)).isEmpty();
    }

    private static Reading reading(String day, int mileageKm) {
        return new Reading(LocalDate.parse(day), mileageKm);
    }
}
