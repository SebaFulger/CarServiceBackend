package com.carservice.servicerecord;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

record UpdateServiceRecordRequest(
        @NotNull UUID mechanicId,
        @NotNull LocalDate serviceDate,
        @NotNull @Min(0) @Max(9_999_999) Integer mileageKm,
        @NotBlank @Size(max = 4000) String description,

        @NotNull @DecimalMin("0") @DecimalMax("9999999999.99") @Digits(integer = 10, fraction = 2)
        BigDecimal total,

        @NotNull Integer version) {

    WorkDetails details() {
        return new WorkDetails(mechanicId, serviceDate, mileageKm, description, total);
    }
}
