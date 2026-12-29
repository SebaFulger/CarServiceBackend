package com.carservice.servicerecord;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** What people enter about a piece of work, in the form it is stored, and the total that follows from it. */
record WorkDetails(
        UUID mechanicId,
        LocalDate serviceDate,
        int mileageKm,
        String description,
        ServiceRecordStatus status,
        @Nullable String warrantyNote,
        List<LineDetails> lines,
        BigDecimal total) {

    WorkDetails(
            UUID mechanicId,
            LocalDate serviceDate,
            int mileageKm,
            String description,
            ServiceRecordStatus status,
            @Nullable String warrantyNote,
            List<LineDetails> lines) {
        this(mechanicId, serviceDate, mileageKm, description, status, warrantyNote, lines, sumOf(lines));
    }

    private static BigDecimal sumOf(List<LineDetails> lines) {
        return lines.stream().map(LineDetails::total).reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
    }
}
