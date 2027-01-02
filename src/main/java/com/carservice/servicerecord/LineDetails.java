package com.carservice.servicerecord;

import com.carservice.jobtemplate.WorkLineKind;
import java.math.BigDecimal;
import java.math.RoundingMode;

/** What people enter about one line of a job, in the form it is stored. */
record LineDetails(WorkLineKind kind, String description, BigDecimal quantity, BigDecimal unitPrice) {

    /** Always the decimals of the database, so that an unchanged line equals the stored one. Never rounds. */
    LineDetails {
        quantity = quantity.setScale(3);
        unitPrice = unitPrice.setScale(2);
    }

    /** The one place that rounds, as the database does for the same line (ADR 0014). */
    BigDecimal total() {
        return quantity.multiply(unitPrice).setScale(2, RoundingMode.HALF_UP);
    }
}
