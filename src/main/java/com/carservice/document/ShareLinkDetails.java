package com.carservice.document;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** @param serviceRecordId null if the link shows the whole history */
record ShareLinkDetails(UUID vehicleId, @Nullable UUID serviceRecordId, Instant expiresAt) {}
