package com.carservice.message;

import com.carservice.customer.ContactChannel;
import com.carservice.jobtemplate.JobTemplateSummary;
import com.carservice.user.MechanicSummary;
import com.carservice.vehicle.VehicleSummary;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * @param vehicle null if it was deleted
 * @param jobTemplate only for maintenance, and null if it was deleted
 * @param recipient the address that was used
 * @param by the colleague who called
 * @param dueAt only while it waits
 */
public record CustomerMessageResponse(
        UUID id,
        MessageKind kind,
        LocalDate aboutOn,
        ContactChannel channel,
        MessageStatus status,
        @Nullable MessageReason reason,
        @Nullable VehicleSummary vehicle,
        @Nullable JobTemplateSummary jobTemplate,
        @Nullable String recipient,
        @Nullable MechanicSummary by,
        Instant createdAt,
        @Nullable Instant dueAt,
        @Nullable Instant sentAt) {

    static CustomerMessageResponse from(CustomerMessageRow row) {
        CustomerMessage message = row.message();
        return new CustomerMessageResponse(
                message.getId(),
                message.getKind(),
                message.getAboutOn(),
                message.getChannel(),
                message.getStatus(),
                message.getReason(),
                row.vehicle() == null ? null : VehicleSummary.from(row.vehicle()),
                row.jobTemplate() == null ? null : new JobTemplateSummary(message.getSubjectId(), row.jobTemplate()),
                message.getRecipient(),
                row.caller() == null ? null : MechanicSummary.from(row.caller()),
                message.getCreatedAt(),
                message.getStatus() == MessageStatus.WAITING ? message.getDueAt() : null,
                message.getSentAt());
    }
}
