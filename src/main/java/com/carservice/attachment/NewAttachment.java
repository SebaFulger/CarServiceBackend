package com.carservice.attachment;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** What its sender says about a file. */
record NewAttachment(UUID vehicleId, @Nullable UUID serviceRecordId, AttachmentKind kind, String fileName) {}
