package com.carservice.document;

import com.carservice.servicerecord.ServiceRecordStatus;
import com.carservice.servicerecord.WorkLineResponse;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** A job as the database gives it, still without its lines. */
record ReportJob(
        UUID id,
        UUID vehicleId,
        LocalDate serviceDate,
        int mileageKm,
        String mechanic,
        String description,
        ServiceRecordStatus status,
        @Nullable String warrantyNote,
        BigDecimal total) {

    Report.Job with(List<WorkLineResponse> lines) {
        return new Report.Job(
                serviceDate, mileageKm, mechanic, description, status.isFinished(), warrantyNote, lines, total);
    }
}
