package com.carservice.document;

import com.carservice.servicerecord.ServiceRecordStatus;
import com.carservice.shop.Currency;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

record ServiceRecordRow(
        UUID id,
        LocalDate serviceDate,
        String licensePlate,
        String brand,
        String model,
        @Nullable String customerName,
        String mechanicName,
        int mileageKm,
        String description,
        ServiceRecordStatus status,
        @Nullable String warrantyNote,
        BigDecimal total,
        Currency currency)
        implements ExportRow {

    static final List<DocumentText> COLUMNS = List.of(
            DocumentText.SERVICE_DATE,
            DocumentText.LICENSE_PLATE,
            DocumentText.BRAND,
            DocumentText.MODEL,
            DocumentText.CUSTOMER,
            DocumentText.MECHANIC,
            DocumentText.MILEAGE,
            DocumentText.DESCRIPTION,
            DocumentText.STATUS,
            DocumentText.WARRANTY,
            DocumentText.TOTAL,
            DocumentText.CURRENCY);

    @Override
    public List<@Nullable Object> cells(Wording words, ZoneId zone) {
        return Arrays.asList(
                serviceDate,
                licensePlate,
                brand,
                model,
                customerName,
                mechanicName,
                mileageKm,
                description,
                words.of("STATUS", status),
                warrantyNote,
                total,
                currency.name());
    }
}
