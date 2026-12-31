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

    static DueVehicleResponse from(DueVehicleRow row, List<DueItem> due) {
        return new DueVehicleResponse(
                row.vehicle(),
                row.customer(),
                row.mileageKm(),
                due.stream().map(DueItem::answer).toList());
    }
}
