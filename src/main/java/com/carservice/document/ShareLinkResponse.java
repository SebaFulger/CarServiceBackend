package com.carservice.document;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

record ShareLinkResponse(
        UUID id, UUID vehicleId, @Nullable UUID serviceRecordId, Instant createdAt, Instant expiresAt) {

    static ShareLinkResponse from(ShareLink link) {
        ShareLinkDetails details = link.details();
        return new ShareLinkResponse(
                link.getId(), details.vehicleId(), details.serviceRecordId(), link.getCreatedAt(), details.expiresAt());
    }
}
