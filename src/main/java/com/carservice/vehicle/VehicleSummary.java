package com.carservice.vehicle;

import java.util.UUID;

/** A vehicle as its work and a check of its VIN name it. */
public record VehicleSummary(UUID id, String licensePlate, String brand, String model) {

    static VehicleSummary from(Vehicle vehicle) {
        VehicleDetails details = vehicle.details();
        return new VehicleSummary(vehicle.getId(), details.licensePlate(), details.brand(), details.model());
    }
}
