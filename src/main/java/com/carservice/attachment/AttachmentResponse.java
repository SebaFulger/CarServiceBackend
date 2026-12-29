package com.carservice.attachment;

import com.carservice.servicerecord.MechanicSummary;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

record AttachmentResponse(
        UUID id,
        UUID vehicleId,
        @Nullable UUID serviceRecordId,
        AttachmentKind kind,
        String fileName,
        String contentType,
        int sizeBytes,
        MechanicSummary uploadedBy,
        Instant createdAt,
        String url) {}
