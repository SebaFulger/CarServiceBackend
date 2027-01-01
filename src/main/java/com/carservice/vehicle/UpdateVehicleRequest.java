package com.carservice.vehicle;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

record UpdateVehicleRequest(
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
        @Size(min = 3, max = 500) String mileageOverrideReason,
        @NotNull Integer version) {

    /** @param customerId stays as it is, because the customer has an operation of its own */
    VehicleDetails details(@Nullable UUID customerId) {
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
