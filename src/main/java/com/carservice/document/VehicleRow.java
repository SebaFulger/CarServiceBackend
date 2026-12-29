package com.carservice.document;

import com.carservice.vehicle.Fuel;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

record VehicleRow(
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
        @Nullable LocalDate inspectionExpiresOn,
        @Nullable LocalDate insuranceExpiresOn,
        @Nullable LocalDate roadTaxExpiresOn,
        @Nullable String customerName,
        @Nullable String customerPhone,
        @Nullable String notes,
        Instant createdAt)
        implements ExportRow {

    static final List<DocumentText> COLUMNS = List.of(
            DocumentText.LICENSE_PLATE,
            DocumentText.VIN,
            DocumentText.BRAND,
            DocumentText.MODEL,
            DocumentText.YEAR,
            DocumentText.ENGINE,
            DocumentText.FUEL,
            DocumentText.COLOUR,
            DocumentText.MILEAGE,
            DocumentText.INSPECTION_EXPIRES_ON,
            DocumentText.INSURANCE_EXPIRES_ON,
            DocumentText.ROAD_TAX_EXPIRES_ON,
            DocumentText.CUSTOMER,
            DocumentText.PHONE,
            DocumentText.NOTES,
            DocumentText.ADDED_ON);

    @Override
    public List<@Nullable Object> cells(Wording words, ZoneId zone) {
        return Arrays.asList(
                licensePlate,
                vin,
                brand,
                model,
                year,
                engine,
                words.of("FUEL", fuel),
                colour,
                mileageKm,
                inspectionExpiresOn,
                insuranceExpiresOn,
                roadTaxExpiresOn,
                customerName,
                customerPhone,
                notes,
                ExportRow.day(createdAt, zone));
    }
}
