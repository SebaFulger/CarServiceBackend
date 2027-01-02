package com.carservice.document;

import com.carservice.shop.ShopDetails;
import java.time.Instant;

/** A report for whoever has a link. Page and PDF are both made from it, so neither can show what is taken out here. */
record ReportForStrangers(Report report, Instant expiresAt) {

    ReportForStrangers {
        report = new Report(
                report.title(),
                withoutTaxId(report.shop()),
                report.logoKey(),
                report.madeOn(),
                withoutMileage(report.car()),
                null,
                report.jobs().stream().map(ReportForStrangers::withoutMechanic).toList(),
                report.olderLeftOut());
    }

    private static ShopDetails withoutTaxId(ShopDetails shop) {
        return new ShopDetails(
                shop.name(),
                null,
                shop.phone(),
                shop.email(),
                shop.website(),
                shop.address(),
                shop.city(),
                shop.currency(),
                shop.language(),
                null,
                shop.reportFooter());
    }

    private static Report.Car withoutMileage(Report.Car car) {
        return new Report.Car(
                car.licensePlate(), car.vin(), car.brand(), car.model(), car.year(), car.engine(), car.fuel(), null);
    }

    private static Report.Job withoutMechanic(Report.Job job) {
        return new Report.Job(
                job.serviceDate(),
                job.mileageKm(),
                null,
                job.description(),
                job.finished(),
                job.warrantyNote(),
                job.lines(),
                job.total());
    }
}
