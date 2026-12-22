package com.carservice.vehicle;

import org.jspecify.annotations.Nullable;

/** What people enter about a vehicle, in the form it is stored. */
record VehicleDetails(
        String licensePlate,
        @Nullable String vin,
        String brand,
        String model,
        @Nullable Integer year,
        @Nullable String customerName,
        @Nullable String customerPhone) {

    VehicleDetails {
        licensePlate = VehicleIdentifiers.normalisePlate(licensePlate);
        vin = vin == null ? null : VehicleIdentifiers.normaliseVin(vin);
    }
}
