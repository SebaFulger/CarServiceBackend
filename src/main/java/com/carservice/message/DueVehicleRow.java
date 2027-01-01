package com.carservice.message;

import com.carservice.customer.CustomerSummary;
import com.carservice.vehicle.VehicleSummary;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** A vehicle with its owner. */
record DueVehicleRow(VehicleSummary vehicle, @Nullable Integer mileageKm, CustomerSummary customer) {

    /** For the query. */
    DueVehicleRow(
            UUID id,
            String licensePlate,
            String brand,
            String model,
            @Nullable Integer mileageKm,
            UUID customerId,
            String name,
            @Nullable String phone) {
        this(
                new VehicleSummary(id, licensePlate, brand, model),
                mileageKm,
                new CustomerSummary(customerId, name, phone));
    }
}
