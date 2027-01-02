package com.carservice.servicerecord;

import com.carservice.customer.CustomerSummary;
import com.carservice.user.MechanicSummary;
import com.carservice.vehicle.VehicleSummary;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** A service record in a list, without its lines. */
public record ServiceRecordItem(
        UUID id,
        VehicleSummary vehicle,
        @Nullable CustomerSummary customer,
        MechanicSummary mechanic,
        LocalDate serviceDate,
        int mileageKm,
        String description,
        ServiceRecordStatus status,
        @Nullable String warrantyNote,
        BigDecimal total,
        Instant createdAt,
        Instant updatedAt,
        int version) {

    /** For the query. With the summaries built inside the select, Hibernate 7.4 sorts by the wrong column. */
    ServiceRecordItem(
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
            ServiceRecordStatus status,
            @Nullable String warrantyNote,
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
                status,
                warrantyNote,
                total,
                createdAt,
                updatedAt,
                version);
    }
}
