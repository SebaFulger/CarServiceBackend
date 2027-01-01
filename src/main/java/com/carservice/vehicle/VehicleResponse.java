package com.carservice.vehicle;

import com.carservice.customer.Customer;
import com.carservice.customer.CustomerSummary;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record VehicleResponse(
        UUID id,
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
        @Nullable CustomerSummary customer,
        Instant createdAt,
        Instant updatedAt,
        int version) {

    public static VehicleResponse from(Vehicle vehicle, @Nullable Customer customer) {
        VehicleDetails details = vehicle.details();
        return new VehicleResponse(
                vehicle.getId(),
                details.licensePlate(),
                details.vin(),
                details.brand(),
                details.model(),
                details.year(),
                details.engine(),
                details.fuel(),
                details.colour(),
                details.mileageKm(),
                details.notes(),
                details.inspectionExpiresOn(),
                details.insuranceExpiresOn(),
                details.roadTaxExpiresOn(),
                customer == null ? null : CustomerSummary.from(customer),
                vehicle.getCreatedAt(),
                vehicle.getUpdatedAt(),
                vehicle.getVersion());
    }
}
