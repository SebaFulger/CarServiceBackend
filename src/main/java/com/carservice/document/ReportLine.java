package com.carservice.document;

import com.carservice.jobtemplate.WorkLineKind;
import com.carservice.servicerecord.WorkLineResponse;
import java.math.BigDecimal;
import java.util.UUID;

/** A line, and the job it belongs to. */
record ReportLine(UUID serviceRecordId, WorkLineResponse line) {

    /** For the query. */
    ReportLine(
            UUID serviceRecordId,
            WorkLineKind kind,
            String description,
            BigDecimal quantity,
            BigDecimal unitPrice,
            BigDecimal lineTotal) {
        this(serviceRecordId, new WorkLineResponse(kind, description, quantity, unitPrice, lineTotal));
    }
}
