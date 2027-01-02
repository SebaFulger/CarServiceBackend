package com.carservice.document;

import com.carservice.tenancy.TenantOwnedEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/** Shows a vehicle's history, or one job, to whoever has the address. The address has the token and this row the hash. */
@Entity
@Immutable
@Table(name = "share_links")
class ShareLink extends TenantOwnedEntity {

    private UUID vehicleId;
    private UUID serviceRecordId;
    private String tokenHash;
    private UUID createdBy;
    private Instant createdAt;
    private Instant expiresAt;

    protected ShareLink() {}

    ShareLink(ShareLinkDetails details, String tokenHash, UUID createdBy, Instant createdAt) {
        this.vehicleId = details.vehicleId();
        this.serviceRecordId = details.serviceRecordId();
        this.tokenHash = tokenHash;
        this.createdBy = createdBy;
        this.createdAt = createdAt;
        this.expiresAt = details.expiresAt();
    }

    ShareLinkDetails details() {
        return new ShareLinkDetails(vehicleId, serviceRecordId, expiresAt);
    }

    String getTokenHash() {
        return tokenHash;
    }

    Instant getCreatedAt() {
        return createdAt;
    }
}
