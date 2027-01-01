package com.carservice.auth;

import com.carservice.tenancy.TenantOwnedEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * One refresh token of a session, as a hash. It starts as the current one and ends either used, once exchanged, or
 * retired, if the client never received it and asked again with its parent.
 */
@Entity
@Table(name = "refresh_tokens")
class RefreshToken extends TenantOwnedEntity {

    private UUID sessionId;
    private UUID parentId;
    private String tokenHash;
    private Instant createdAt;
    private Instant expiresAt;
    private Instant usedAt;
    private Instant retiredAt;

    protected RefreshToken() {}

    RefreshToken(UUID sessionId, @Nullable UUID parentId, String tokenHash, Instant createdAt, Instant expiresAt) {
        this.sessionId = sessionId;
        this.parentId = parentId;
        this.tokenHash = tokenHash;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    boolean isCurrent() {
        return usedAt == null && retiredAt == null;
    }

    boolean isExpired(Instant now) {
        return !expiresAt.isAfter(now);
    }

    void use(Instant now) {
        usedAt = now;
    }

    void retire(Instant now) {
        retiredAt = now;
    }

    /** Then nobody has ever used the token that this one was exchanged for, and maybe nobody has received it. */
    boolean isParentOf(RefreshToken current) {
        return getId().equals(current.parentId);
    }

    boolean wasUsedWithin(Duration window, Instant now) {
        return usedAt != null && !usedAt.plus(window).isBefore(now);
    }
}
