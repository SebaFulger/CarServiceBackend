package com.carservice.servicerecord;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

record UpdateServiceRecordRequest(
        @NotNull UUID mechanicId,
        @NotNull LocalDate serviceDate,
        @NotNull @Min(0) @Max(9_999_999) Integer mileageKm,
        @NotBlank @Size(max = 4000) String description,
        @NotNull ServiceRecordStatus status,
        @Size(max = 200) String warrantyNote,
        @Size(max = 50) List<@NotNull @Valid WorkLineRequest> lines,
        @Size(max = 10) List<@NotNull UUID> jobTemplateIds,
        @Size(min = 3, max = 500) String mileageOverrideReason,
        @NotNull Integer version) {

    /** Without the types: apps from before Phase 5 do not send any, and some may not exist. */
    WorkDetails details() {
        List<LineDetails> stored = lines == null
                ? List.of()
                : lines.stream().map(WorkLineRequest::details).toList();
        return new WorkDetails(mechanicId, serviceDate, mileageKm, description, status, warrantyNote, stored, Set.of());
    }
}
