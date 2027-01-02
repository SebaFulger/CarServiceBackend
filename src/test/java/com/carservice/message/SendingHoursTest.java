package com.carservice.message;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.ZoneId;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Bucharest is two hours ahead of UTC in winter and three in summer. */
class SendingHoursTest {

    private static final ZoneId ZONE = ZoneId.of("Europe/Bucharest");

    @ParameterizedTest
    @CsvSource({
        // Tuesday
        "INSPECTION, 2027-01-12T07:59:59Z, 2027-01-12T08:00:00Z",
        "INSPECTION, 2027-01-12T17:59:59Z, 2027-01-12T17:59:59Z",
        "INSPECTION, 2027-01-12T18:00:00Z, 2027-01-13T08:00:00Z",
        "APPOINTMENT, 2027-01-12T06:59:59Z, 2027-01-12T07:00:00Z",
        "APPOINTMENT, 2027-01-12T18:00:00Z, 2027-01-13T07:00:00Z",
        "APPOINTMENT_REMINDER, 2027-01-12T07:30:00Z, 2027-01-12T08:00:00Z",
        // From Saturday evening over the Sunday on which summer time begins, and the one on which it ends
        "MAINTENANCE, 2027-03-27T18:00:00Z, 2027-03-29T07:00:00Z",
        "APPOINTMENT_REMINDER, 2027-03-27T18:00:00Z, 2027-03-28T07:00:00Z",
        "APPOINTMENT, 2027-03-28T00:30:00Z, 2027-03-28T06:00:00Z",
        "ROAD_TAX, 2027-10-30T18:00:00Z, 2027-11-01T08:00:00Z",
        "APPOINTMENT_REMINDER, 2027-10-30T18:00:00Z, 2027-10-31T08:00:00Z",
        "APPOINTMENT, 2027-10-31T00:30:00Z, 2027-10-31T07:00:00Z"
    })
    void waitsForTheNextMomentThatIsAllowed(MessageKind kind, Instant earliest, Instant allowed) {
        assertThat(hours(9, 20).firstFrom(earliest, ZONE, kind)).isEqualTo(allowed);
    }

    /** In a local stack, or a browser test would fail every Sunday. */
    @ParameterizedTest
    @CsvSource({"INSPECTION, 2027-03-28T00:30:00Z", "APPOINTMENT, 2027-01-12T23:59:59Z"})
    void allowsEveryMomentIfTheHoursAreTheWholeDay(MessageKind kind, Instant any) {
        assertThat(hours(0, 24).firstFrom(any, ZONE, kind)).isEqualTo(any);
    }

    private static SendingHours hours(int from, int to) {
        return new SendingHours(new MessageProperties("", from, to, 5, 300, 30, 1000, 100, 10, 1000));
    }
}
