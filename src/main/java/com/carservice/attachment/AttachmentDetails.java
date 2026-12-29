package com.carservice.attachment;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** @param fileName as its sender calls it. Only for people to read, never part of a path, a key or a header. */
record AttachmentDetails(
        UUID vehicleId,
        @Nullable UUID serviceRecordId,
        AttachmentKind kind,
        String fileName,
        String contentType,
        int sizeBytes) {}
