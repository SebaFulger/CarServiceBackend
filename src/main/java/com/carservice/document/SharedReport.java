package com.carservice.document;

import com.carservice.common.Language;
import com.carservice.servicerecord.WorkLineResponse;
import com.carservice.shop.Currency;
import com.carservice.shop.ShopDetails;
import com.carservice.vehicle.Fuel;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * The page behind a share link. It has records of its own, so that a new field of a vehicle or a job cannot slip in.
 */
record SharedReport(
        SharedShop shop,
        SharedVehicle vehicle,
        List<SharedJob> jobs,
        Currency currency,
        Language language,
        Instant expiresAt) {

    /** @param logoUrl works for a few minutes, for anyone who has it */
    static SharedReport from(ReportForStrangers shown, @Nullable String logoUrl) {
        Report report = shown.report();
        ShopDetails shop = report.shop();
        Report.Car car = report.car();
        return new SharedReport(
                new SharedShop(
                        shop.name(), shop.phone(), shop.email(), shop.website(), shop.address(), shop.city(), logoUrl),
                new SharedVehicle(
                        car.licensePlate(), car.vin(), car.brand(), car.model(), car.year(), car.engine(), car.fuel()),
                report.jobs().stream().map(SharedJob::from).toList(),
                shop.currency(),
                shop.language(),
                shown.expiresAt());
    }

    record SharedShop(
            String name,
            @Nullable String phone,
            @Nullable String email,
            @Nullable String website,
            @Nullable String address,
            @Nullable String city,
            @Nullable String logoUrl) {}

    record SharedVehicle(
            String licensePlate,
            @Nullable String vin,
            String brand,
            String model,
            @Nullable Integer year,
            @Nullable String engine,
            @Nullable Fuel fuel) {}

    record SharedJob(
            LocalDate serviceDate,
            int mileageKm,
            String description,
            @Nullable String warrantyNote,
            List<WorkLineResponse> lines,
            BigDecimal total) {

        static SharedJob from(Report.Job job) {
            return new SharedJob(
                    job.serviceDate(),
                    job.mileageKm(),
                    job.description(),
                    job.warrantyNote(),
                    job.lines(),
                    job.total());
        }
    }
}
