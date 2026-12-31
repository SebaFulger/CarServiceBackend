package com.carservice.appointment;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.UUID;

record CreateTimeOffRequest(
        UUID mechanicId,
        @NotNull LocalDate fromDay,
        @NotNull LocalDate toDay,
        @Size(max = 500) String notes) {

    TimeOffDetails details() {
        return new TimeOffDetails(mechanicId, fromDay, toDay, notes);
    }
}
