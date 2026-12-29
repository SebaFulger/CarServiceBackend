package com.carservice.servicerecord;

import com.carservice.jobtemplate.WorkLineKind;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

record WorkLineRequest(
        @NotNull WorkLineKind kind,
        @NotBlank @Size(max = 200) String description,

        @NotNull @DecimalMin("0.001") @DecimalMax("999999.999") @Digits(integer = 6, fraction = 3)
        BigDecimal quantity,

        @NotNull @DecimalMin("0") @DecimalMax("9999999999.99") @Digits(integer = 10, fraction = 2)
        BigDecimal unitPrice) {

    LineDetails details() {
        return new LineDetails(kind, description, quantity, unitPrice);
    }
}
