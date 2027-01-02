package com.carservice.document;

import com.carservice.common.Language;
import com.carservice.jobtemplate.WorkLineKind;
import com.carservice.servicerecord.WorkLineResponse;
import com.carservice.shop.Currency;
import com.carservice.shop.ShopDetails;
import com.carservice.vehicle.Fuel;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Reports as the database would give them. A test changes only what it is about. */
final class Reports {

    static final WorkLineResponse LABOUR = line(WorkLineKind.LABOR, "Înlocuit plăcuțe față", "1.5", "180.00", "270.00");
    static final WorkLineResponse PART = line(WorkLineKind.PART, "Plăcuțe de frână", "1", "1710.50", "1710.50");

    private Reports() {}

    static ShopDetails shop(String name, String footer) {
        return new ShopDetails(
                name,
                "RO12345678",
                "0700 000 100",
                "atelier@nord.test",
                "https://nord.test",
                "Strada Fabricii 12",
                "Cluj-Napoca",
                Currency.RON,
                Language.RO,
                null,
                footer);
    }

    static Report.Car car() {
        return new Report.Car(
                "CJ12STF", "UU1KSD0A658000001", "Dacia", "Logan", 2018, "1.5 dCi 90 CP", Fuel.DIESEL, 125_000);
    }

    static Report.Job job(String description, WorkLineResponse... lines) {
        return new Report.Job(
                LocalDate.of(2026, 1, 15),
                125_000,
                "Vlad Câmpean",
                description,
                true,
                "12 luni la piese",
                List.of(lines),
                new BigDecimal("1980.50"));
    }

    static Report history(Report.Owner owner, Report.Job... jobs) {
        return history(shop("Atelier Nord", "Vă mulțumim!"), owner, jobs);
    }

    static Report history(ShopDetails shop, Report.Owner owner, Report.Job... jobs) {
        return new Report(
                DocumentText.HISTORY, shop, null, LocalDate.of(2026, 12, 29), car(), owner, List.of(jobs), false);
    }

    static WorkLineResponse line(
            WorkLineKind kind, String description, String quantity, String unitPrice, String total) {
        return new WorkLineResponse(
                kind, description, new BigDecimal(quantity), new BigDecimal(unitPrice), new BigDecimal(total));
    }
}
