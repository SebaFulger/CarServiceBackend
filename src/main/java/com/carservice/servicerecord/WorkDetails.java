package com.carservice.servicerecord;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** What people enter about a piece of work, in the form it is stored. */
record WorkDetails(UUID mechanicId, LocalDate serviceDate, int mileageKm, String description, BigDecimal total) {

    /** Always two decimals, so that an amount sent as 1e3 comes back as 1000.00. Never rounds: more is refused. */
    WorkDetails {
        total = total.setScale(2);
    }
}
