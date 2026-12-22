package com.carservice.vehicle;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

record VehicleResponse(
        UUID id,
        String licensePlate,
        @Nullable String vin,
        String brand,
        String model,
        @Nullable Integer year,
        @Nullable String customerName,
        @Nullable String customerPhone,
        Instant createdAt,
        Instant updatedAt,
        int version) {

    static VehicleResponse from(Vehicle vehicle) {
        return new VehicleResponse(
                vehicle.getId(),
                vehicle.getLicensePlate(),
                vehicle.getVin(),
                vehicle.getBrand(),
                vehicle.getModel(),
                vehicle.getYear(),
                vehicle.getCustomerName(),
                vehicle.getCustomerPhone(),
                vehicle.getCreatedAt(),
                vehicle.getUpdatedAt(),
                vehicle.getVersion());
    }
}
