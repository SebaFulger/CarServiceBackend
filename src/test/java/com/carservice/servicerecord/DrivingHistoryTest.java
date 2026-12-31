package com.carservice.servicerecord;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.maintenance.Driving;
import com.carservice.maintenance.Reading;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The numbers are those of docs/phase-5-plan.md, and written out by hand. */
class DrivingHistoryTest {

    @Test
    void goesFromTheFirstToTheLastReading() {
        Driving driving = DrivingHistory.of(newestFirst("2026-07-01 109000", "2026-04-10 103000", "2026-01-01 100000"));

        assertThat(driving).isEqualTo(new Driving(null, reading("2026-07-01 109000"), 9_000, 181));
    }

    @Test
    void needsNinetyDays() {
        assertThat(DrivingHistory.of(newestFirst("2026-03-22 104000", "2026-01-01 100000")))
                .as("80 days")
                .isEqualTo(new Driving(null, reading("2026-03-22 104000"), 0, 0));
        assertThat(DrivingHistory.of(newestFirst("2026-03-31 104000", "2026-01-01 100000")))
                .as("89 days")
                .isEqualTo(new Driving(null, reading("2026-03-31 104000"), 0, 0));
        assertThat(DrivingHistory.of(newestFirst("2026-04-01 104000", "2026-01-01 100000")))
                .as("90 days")
                .isEqualTo(new Driving(null, reading("2026-04-01 104000"), 4_000, 90));
    }

    @Test
    void looksBackTwoYears() {
        assertThat(DrivingHistory.of(newestFirst("2026-07-01 109000", "2024-07-01 80000", "2024-06-30 10000")))
                .isEqualTo(new Driving(null, reading("2026-07-01 109000"), 29_000, 730));
    }

    @Test
    void forgetsWhatWasReadBeforeANewOdometer() {
        assertThat(DrivingHistory.of(
                        newestFirst("2026-07-01 3000", "2026-03-10 5", "2026-03-01 200000", "2026-01-01 190000")))
                .isEqualTo(new Driving(LocalDate.parse("2026-03-10"), reading("2026-07-01 3000"), 2_995, 113));
        assertThat(DrivingHistory.of(newestFirst("2026-04-01 500", "2026-03-10 5", "2025-01-01 200000")))
                .as("22 days with the new one")
                .isEqualTo(new Driving(LocalDate.parse("2026-03-10"), reading("2026-04-01 500"), 0, 0));
    }

    /** Older than two years, and still the reason why the kilometres of a timing belt say nothing any more. */
    @Test
    void remembersANewOdometerForLongerThanTwoYears() {
        assertThat(DrivingHistory.of(newestFirst("2026-07-01 40000", "2023-03-10 5", "2023-03-01 200000"))
                        .newOdometerOn())
                .isEqualTo(LocalDate.parse("2023-03-10"));
    }

    @Test
    void takesNobodyForFasterThanThreeHundredKilometresADay() {
        assertThat(DrivingHistory.of(newestFirst("2026-04-11 1425000", "2026-01-01 142500")))
                .isEqualTo(new Driving(null, reading("2026-04-11 1425000"), 30_000, 100));
    }

    @Test
    void knowsNothingWithoutJobs() {
        assertThat(DrivingHistory.of(List.of())).isEqualTo(new Driving(null, null, 0, 0));
    }

    private static List<Reading> newestFirst(String... readings) {
        return Arrays.stream(readings).map(DrivingHistoryTest::reading).toList();
    }

    private static Reading reading(String text) {
        String[] parts = text.split(" ");
        return new Reading(LocalDate.parse(parts[0]), Integer.parseInt(parts[1]));
    }
}
