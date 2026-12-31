package com.carservice.appointment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ApiFieldError;
import com.carservice.common.error.FieldErrorCode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SlotTest {

    private static final ZoneId BUCHAREST = ZoneId.of("Europe/Bucharest");

    @ParameterizedTest
    @CsvSource({
        "2027-03-27, 10:00, 11:00, 2027-03-27T08:00:00Z, 2027-03-27T09:00:00Z",
        "2027-03-28, 10:00, 11:00, 2027-03-28T07:00:00Z, 2027-03-28T08:00:00Z",
        "2027-03-28, 02:59, 04:00, 2027-03-28T00:59:00Z, 2027-03-28T01:00:00Z",
        "2027-10-31, 03:00, 04:00, 2027-10-31T00:00:00Z, 2027-10-31T02:00:00Z"
    })
    void isWhatTheClockOfTheShopSays(LocalDate day, LocalTime start, LocalTime end, Instant startsAt, Instant endsAt) {
        assertThat(Slot.of(day, start, end, BUCHAREST)).isEqualTo(new Slot(startsAt, endsAt));
    }

    @ParameterizedTest
    @CsvSource({
        "2027-01-12, 10:00, 10:00, endTime",
        "2027-01-12, 10:00, 09:59, endTime",
        "2027-03-28, 03:00, 05:00, startTime",
        "2027-03-28, 03:59, 05:00, startTime",
        "2027-03-28, 02:00, 03:30, endTime"
    })
    void refusesWhatNoClockShows(LocalDate day, LocalTime start, LocalTime end, String field) {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> Slot.of(day, start, end, BUCHAREST))
                .satisfies(refusal -> assertThat(refusal.fieldErrors())
                        .containsExactly(new ApiFieldError(field, FieldErrorCode.OUT_OF_RANGE)));
    }

    @Test
    void hasDaysOfTwentyThreeAndTwentyFiveHours() {
        assertThat(hoursOf("2027-03-28", "2027-03-28")).isEqualTo(23);
        assertThat(hoursOf("2027-10-31", "2027-10-31")).isEqualTo(25);
        assertThat(hoursOf("2027-01-12", "2027-01-13")).isEqualTo(48);
    }

    private static long hoursOf(String from, String to) {
        Slot days = Slot.ofDays(LocalDate.parse(from), LocalDate.parse(to), BUCHAREST);
        return Duration.between(days.startsAt(), days.endsAt()).toHours();
    }
}
