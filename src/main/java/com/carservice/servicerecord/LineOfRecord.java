package com.carservice.servicerecord;

import com.carservice.jobtemplate.WorkLineKind;
import java.math.BigDecimal;
import java.util.UUID;

/** A line, and the job it belongs to. */
record LineOfRecord(UUID serviceRecordId, WorkLineResponse line) {

    /** For the query. */
    LineOfRecord(
            UUID serviceRecordId,
            WorkLineKind kind,
            String description,
            BigDecimal quantity,
            BigDecimal unitPrice,
            BigDecimal lineTotal) {
        this(serviceRecordId, new WorkLineResponse(kind, description, quantity, unitPrice, lineTotal));
    }
}
