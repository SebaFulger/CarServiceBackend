package com.carservice.vehicle;

import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** What people enter about a vehicle, in the form it is stored. */
record VehicleDetails(
        String licensePlate,
        @Nullable String vin,
        String brand,
        String model,
        @Nullable Integer year,
        @Nullable String engine,
        @Nullable Fuel fuel,
        @Nullable String colour,
        @Nullable Integer mileageKm,
        @Nullable String notes,
        @Nullable LocalDate inspectionExpiresOn,
        @Nullable LocalDate insuranceExpiresOn,
        @Nullable LocalDate roadTaxExpiresOn,
        @Nullable UUID customerId) {

    VehicleDetails {
        licensePlate = VehicleIdentifiers.normalisePlate(licensePlate);
        vin = vin == null ? null : VehicleIdentifiers.normaliseVin(vin);
    }
}
