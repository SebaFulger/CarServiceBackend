package com.carservice.servicerecord;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ApiFieldError;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.error.FieldErrorCode;
import com.carservice.vehicle.Vehicle;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class MileageRuleTest {

    private static final LocalDate DAY = LocalDate.parse("2026-12-22");
    private static final UUID VEHICLE = UUID.randomUUID();
    private static final UUID RECORD = UUID.randomUUID();
    private static final WorkDetails WORK = new WorkDetails(
            UUID.randomUUID(), DAY, 125_000, "Schimb ulei", ServiceRecordStatus.DONE, null, List.of(), Set.of());

    private final ServiceRecordRepository records = mock();
    private final Vehicle vehicle = mock();
    private final MileageRule rule = new MileageRule(records);

    @BeforeEach
    void identifyVehicle() {
        when(vehicle.getId()).thenReturn(VEHICLE);
    }

    @Test
    void givesTheMileageOfTheNewestWorkToTheVehicle() {
        assertThat(rule.apply(vehicle, null, WORK, "Alt kilometraj la bord")).isNull();

        verify(vehicle).updateMileage(125_000);
    }

    @Test
    void leavesTheVehicleAloneForOlderWork() {
        when(records.existsAfter(VEHICLE, DAY, RECORD)).thenReturn(true);
        when(vehicle.wouldLoseKilometres(125_000)).thenReturn(true);

        assertThat(rule.apply(vehicle, RECORD, WORK, null)).isNull();

        verify(vehicle, never()).updateMileage(anyInt());
    }

    @Test
    void refusesTheNewestWorkWithLessThanTheVehicle() {
        when(vehicle.wouldLoseKilometres(125_000)).thenReturn(true);

        assertConflict();

        assertThat(rule.apply(vehicle, null, WORK, "Alt kilometraj la bord")).isEqualTo("Alt kilometraj la bord");
        verify(vehicle).updateMileage(125_000);
    }

    /** The past beyond the vehicle is no neighbour of the newest work. */
    @Test
    void asksOnlyTheVehicleAboutTheNewestWork() {
        when(records.findMileageBefore(VEHICLE, DAY, null)).thenReturn(Optional.of(200_000));

        assertThat(rule.apply(vehicle, null, WORK, null)).isNull();

        verify(vehicle).updateMileage(125_000);
    }

    /** In the last three rows the odometer was replaced between the two neighbours. */
    @ParameterizedTest
    @CsvSource({
        "125000, 125000, true",
        "125001, 130000, false",
        "120000, 124999, false",
        "125000, , true",
        "125001, , false",
        ", 125000, true",
        ", 124999, false",
        "125000, 500, true",
        "200000, 125000, true",
        "200000, 124999, false"
    })
    void comparesOlderWorkWithItsTwoNeighbours(Integer before, Integer after, boolean fits) {
        when(records.existsAfter(VEHICLE, DAY, RECORD)).thenReturn(true);
        when(records.findMileageBefore(VEHICLE, DAY, RECORD)).thenReturn(Optional.ofNullable(before));
        when(records.findMileageAfter(VEHICLE, DAY, RECORD)).thenReturn(Optional.ofNullable(after));

        String neededReason = rule.apply(vehicle, RECORD, WORK, "Alt kilometraj la bord");

        assertThat(neededReason).isEqualTo(fits ? null : "Alt kilometraj la bord");
        verify(vehicle, never()).updateMileage(anyInt());
    }

    @Test
    void refusesOlderWorkThatDoesNotFitAndLeavesTheVehicleAlone() {
        when(records.existsAfter(VEHICLE, DAY, null)).thenReturn(true);
        when(records.findMileageAfter(VEHICLE, DAY, null)).thenReturn(Optional.of(124_999));

        assertConflict();

        assertThat(rule.apply(vehicle, null, WORK, "Alt kilometraj la bord")).isEqualTo("Alt kilometraj la bord");
        verify(vehicle, never()).updateMileage(anyInt());
    }

    private void assertConflict() {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> rule.apply(vehicle, null, WORK, null))
                .satisfies(refusal -> {
                    assertThat(refusal.code()).isEqualTo(ErrorCode.MILEAGE_CONFLICT);
                    assertThat(refusal.fieldErrors())
                            .containsExactly(new ApiFieldError("mileageKm", FieldErrorCode.OUT_OF_ORDER));
                });
        verify(vehicle, never()).updateMileage(anyInt());
    }
}
