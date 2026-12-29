package com.carservice.document;

import com.carservice.customer.CustomerSummary;
import com.carservice.vehicle.VehicleSummary;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

record SearchResultsResponse(
        List<CustomerSummary> customers, List<FoundVehicle> vehicles, List<FoundServiceRecord> serviceRecords) {

    /** @param customerName of the owner of today */
    record FoundVehicle(
            UUID id,
            String licensePlate,
            String brand,
            String model,
            @Nullable String customerName) {}

    record FoundServiceRecord(UUID id, VehicleSummary vehicle, LocalDate serviceDate, String description) {

        /** For the query, for the same reason as in the list of service records. */
        FoundServiceRecord(
                UUID id,
                UUID vehicleId,
                String licensePlate,
                String brand,
                String model,
                LocalDate serviceDate,
                String description) {
            this(id, new VehicleSummary(vehicleId, licensePlate, brand, model), serviceDate, description);
        }
    }
}
