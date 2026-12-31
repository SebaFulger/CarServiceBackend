package com.carservice.message;

import com.carservice.customer.CustomerSummary;
import com.carservice.vehicle.VehicleSummary;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** @param due the earliest first */
record DueVehicleResponse(
        VehicleSummary vehicle,
        CustomerSummary customer,
        @Nullable Integer mileageKm,
        List<DueItemResponse> due) {

    static DueVehicleResponse from(DueVehicleRow row, List<DueItem> due, TellingHistory history) {
        return new DueVehicleResponse(
                row.vehicle(),
                row.customer(),
                row.mileageKm(),
                due.stream()
                        .map(item -> DueItemResponse.from(
                                item, history.lastTold(item.topic()).orElse(null)))
                        .toList());
    }
}
