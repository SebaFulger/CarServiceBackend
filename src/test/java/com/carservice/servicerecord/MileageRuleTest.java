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
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MileageRuleTest {

    private static final LocalDate DAY = LocalDate.parse("2026-12-22");
    private static final UUID VEHICLE = UUID.randomUUID();
    private static final UUID RECORD = UUID.randomUUID();
    private static final WorkDetails WORK =
            new WorkDetails(UUID.randomUUID(), DAY, 125_000, "Schimb ulei", ServiceRecordStatus.DONE, null, List.of());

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

    @Test
    void refusesWorkThatDoesNotFitTheDaysAroundIt() {
        when(records.existsAfter(VEHICLE, DAY, null)).thenReturn(true);
        when(records.existsOutOfOrder(VEHICLE, DAY, 125_000, null)).thenReturn(true);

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
