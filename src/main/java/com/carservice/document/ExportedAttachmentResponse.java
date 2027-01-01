package com.carservice.document;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** The file itself is downloaded from the page of the vehicle. */
record ExportedAttachmentResponse(
        UUID vehicleId,
        @Nullable UUID serviceRecordId,
        String fileName,
        String contentType,
        int sizeBytes,
        Instant createdAt) {}
