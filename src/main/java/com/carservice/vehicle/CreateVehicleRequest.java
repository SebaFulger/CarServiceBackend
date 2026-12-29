package com.carservice.vehicle;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.UUID;

record CreateVehicleRequest(
        @NotBlank @Size(max = 20) @ValidPlate String licensePlate,
        @Size(max = 25) @ValidVin String vin,
        @NotBlank @Size(max = 60) String brand,
        @NotBlank @Size(max = 60) String model,
        @Min(1900) Integer year,
        @Size(max = 60) String engine,
        Fuel fuel,
        @Size(max = 40) String colour,
        @Min(0) @Max(9_999_999) Integer mileageKm,
        @Size(max = 2000) String notes,
        @PossibleExpiry LocalDate inspectionExpiresOn,
        @PossibleExpiry LocalDate insuranceExpiresOn,
        @PossibleExpiry LocalDate roadTaxExpiresOn,
        UUID customerId) {

    VehicleDetails details() {
        return new VehicleDetails(
                licensePlate,
                vin,
                brand,
                model,
                year,
                engine,
                fuel,
                colour,
                mileageKm,
                notes,
                inspectionExpiresOn,
                insuranceExpiresOn,
                roadTaxExpiresOn,
                customerId);
    }
}
