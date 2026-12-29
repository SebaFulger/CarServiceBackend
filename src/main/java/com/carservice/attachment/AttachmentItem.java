package com.carservice.attachment;

import com.carservice.servicerecord.MechanicSummary;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** A row of a list, as the database gives it. */
record AttachmentItem(
        UUID id,
        UUID shopId,
        UUID vehicleId,
        @Nullable UUID serviceRecordId,
        AttachmentKind kind,
        String fileName,
        String contentType,
        int sizeBytes,
        UUID uploaderId,
        String uploaderName,
        Instant createdAt) {

    /** @param url works for a few minutes, for anyone who has it */
    AttachmentResponse at(String url) {
        return new AttachmentResponse(
                id,
                vehicleId,
                serviceRecordId,
                kind,
                fileName,
                contentType,
                sizeBytes,
                new MechanicSummary(uploaderId, uploaderName),
                createdAt,
                url);
    }
}
