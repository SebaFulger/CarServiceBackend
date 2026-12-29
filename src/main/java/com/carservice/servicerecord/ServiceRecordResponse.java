package com.carservice.servicerecord;

import com.carservice.customer.CustomerSummary;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

record ServiceRecordResponse(
        UUID id,
        VehicleSummary vehicle,
        @Nullable CustomerSummary customer,
        MechanicSummary mechanic,
        LocalDate serviceDate,
        int mileageKm,
        String description,
        BigDecimal total,
        Instant createdAt,
        Instant updatedAt,
        int version) {

    /** For the query. With the summaries built inside the select, Hibernate 7.4 sorts by the wrong column. */
    ServiceRecordResponse(
            UUID id,
            UUID vehicleId,
            String licensePlate,
            String brand,
            String model,
            @Nullable UUID customerId,
            @Nullable String customerName,
            @Nullable String customerPhone,
            UUID mechanicId,
            String mechanicName,
            LocalDate serviceDate,
            int mileageKm,
            String description,
            BigDecimal total,
            Instant createdAt,
            Instant updatedAt,
            int version) {
        this(
                id,
                new VehicleSummary(vehicleId, licensePlate, brand, model),
                customerId == null ? null : new CustomerSummary(customerId, customerName, customerPhone),
                new MechanicSummary(mechanicId, mechanicName),
                serviceDate,
                mileageKm,
                description,
                total,
                createdAt,
                updatedAt,
                version);
    }

    record VehicleSummary(UUID id, String licensePlate, String brand, String model) {}

    record MechanicSummary(UUID id, String fullName) {}
}
