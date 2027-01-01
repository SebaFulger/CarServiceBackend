package com.carservice.jobtemplate;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import org.jspecify.annotations.Nullable;

/**
 * One line of a common job, the same in a request and in an answer.
 *
 * @param unitPrice null if it is known only when the work is done
 */
record TemplateLine(
        @NotNull WorkLineKind kind,
        @NotBlank @Size(max = 200) String description,

        @NotNull @DecimalMin("0.001") @DecimalMax("999999.999") @Digits(integer = 6, fraction = 3)
        BigDecimal quantity,

        @Nullable @DecimalMin("0") @DecimalMax("9999999999.99") @Digits(integer = 10, fraction = 2)
        BigDecimal unitPrice) {

    /** With the decimals of the database, so that an unchanged line equals the stored one. Never rounds. */
    TemplateLine asStored() {
        return new TemplateLine(
                kind, description, quantity.setScale(3), unitPrice == null ? null : unitPrice.setScale(2));
    }
}
