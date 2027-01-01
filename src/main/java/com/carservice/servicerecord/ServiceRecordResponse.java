package com.carservice.servicerecord;

import com.carservice.customer.CustomerSummary;
import com.carservice.jobtemplate.JobTemplateSummary;
import com.carservice.user.MechanicSummary;
import com.carservice.vehicle.VehicleSummary;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record ServiceRecordResponse(
        UUID id,
        VehicleSummary vehicle,
        @Nullable CustomerSummary customer,
        MechanicSummary mechanic,
        LocalDate serviceDate,
        int mileageKm,
        String description,
        ServiceRecordStatus status,
        @Nullable String warrantyNote,
        List<WorkLineResponse> lines,
        List<JobTemplateSummary> jobTemplates,
        BigDecimal total,
        Instant createdAt,
        Instant updatedAt,
        int version) {

    static ServiceRecordResponse from(
            ServiceRecordItem record, List<WorkLineResponse> lines, List<JobTemplateSummary> jobTemplates) {
        return new ServiceRecordResponse(
                record.id(),
                record.vehicle(),
                record.customer(),
                record.mechanic(),
                record.serviceDate(),
                record.mileageKm(),
                record.description(),
                record.status(),
                record.warrantyNote(),
                lines,
                jobTemplates,
                record.total(),
                record.createdAt(),
                record.updatedAt(),
                record.version());
    }
}
