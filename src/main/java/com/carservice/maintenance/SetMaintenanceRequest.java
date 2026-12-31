package com.carservice.maintenance;

import com.carservice.jobtemplate.MaintenanceInterval;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.LocalDate;

record SetMaintenanceRequest(
        @Min(500) @Max(500_000) Integer intervalKm,
        @Min(1) @Max(240) Integer intervalMonths,
        LocalDate doneOn,
        @Min(0) @Max(9_999_999) Integer doneKm,
        Integer version) {

    MaintenanceInterval interval() {
        return new MaintenanceInterval(intervalKm, intervalMonths);
    }
}
