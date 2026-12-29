package com.carservice.document;

import com.carservice.servicerecord.WorkLineResponse;
import com.carservice.shop.ShopDetails;
import com.carservice.vehicle.Fuel;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Everything that one PDF shows.
 *
 * @param title a history, or the report of one job
 * @param logoKey of the file in the storage
 * @param madeOn the day in the shop
 * @param jobs newest first
 * @param olderLeftOut whether there are more jobs than fit into one document
 */
record Report(
        DocumentText title,
        ShopDetails shop,
        @Nullable String logoKey,
        LocalDate madeOn,
        Car car,
        @Nullable Owner owner,
        List<Job> jobs,
        boolean olderLeftOut) {

    record Car(
            String licensePlate,
            @Nullable String vin,
            String brand,
            String model,
            @Nullable Integer year,
            @Nullable String engine,
            @Nullable Fuel fuel,
            @Nullable Integer mileageKm) {}

    record Owner(String name, @Nullable String phone) {}

    /** @param mechanic null in a document for strangers */
    record Job(
            LocalDate serviceDate,
            int mileageKm,
            @Nullable String mechanic,
            String description,
            boolean finished,
            @Nullable String warrantyNote,
            List<WorkLineResponse> lines,
            BigDecimal total) {}
}
