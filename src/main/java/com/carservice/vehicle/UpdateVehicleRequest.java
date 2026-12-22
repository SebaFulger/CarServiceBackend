package com.carservice.vehicle;

import com.carservice.common.PhoneFormat;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

record UpdateVehicleRequest(
        @NotBlank @Size(max = 20) @ValidPlate String licensePlate,
        @Size(max = 25) @ValidVin String vin,
        @NotBlank @Size(max = 60) String brand,
        @NotBlank @Size(max = 60) String model,
        @Min(1900) Integer year,
        @Size(max = 120) String customerName,
        @Pattern(regexp = PhoneFormat.REGEX) String customerPhone,
        @NotNull Integer version) {

    VehicleDetails details() {
        return new VehicleDetails(licensePlate, vin, brand, model, year, customerName, customerPhone);
    }
}
