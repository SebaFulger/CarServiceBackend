package com.carservice.auth;

import com.carservice.tenancy.TenantOwnedEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** One sign-in on one device. */
@Entity
@Table(name = "user_sessions")
class UserSession extends TenantOwnedEntity {

    private UUID userId;

    @Enumerated(EnumType.STRING)
    private SessionClient client;

    private Instant createdAt;
    private Instant expiresAt;
    private Instant revokedAt;

    protected UserSession() {}

    UserSession(UUID userId, SessionClient client, Instant createdAt, Instant expiresAt) {
        this.userId = userId;
        this.client = client;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    boolean isOpen(Instant now) {
        return revokedAt == null && expiresAt.isAfter(now);
    }

    boolean belongsTo(SessionClient presentedBy) {
        return client == presentedBy;
    }

    void revoke(Instant now) {
        if (revokedAt == null) {
            revokedAt = now;
        }
    }

    UUID getUserId() {
        return userId;
    }

    Instant getExpiresAt() {
        return expiresAt;
    }
}
