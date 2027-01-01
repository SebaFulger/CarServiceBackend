package com.carservice.user;

import com.carservice.tenancy.Role;
import com.carservice.tenancy.TenantOwnedEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Someone who was asked to join the shop and has not answered. The email has the token, this row its hash. */
@Entity
@Table(name = "invitations")
class Invitation extends TenantOwnedEntity {

    private String email;

    @Enumerated(EnumType.STRING)
    private Role role;

    private UUID invitedBy;
    private String tokenHash;
    private Instant createdAt;
    private Instant expiresAt;

    protected Invitation() {}

    Invitation(String email, Role role, UUID invitedBy, Instant createdAt, Instant expiresAt) {
        this.email = email;
        this.role = role;
        this.invitedBy = invitedBy;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    InvitationDetails details() {
        return new InvitationDetails(email, role);
    }

    /** Replaces the token of an earlier attempt to send the email. */
    void giveToken(String tokenHash) {
        this.tokenHash = tokenHash;
    }

    boolean isExpired(Instant now) {
        return !expiresAt.isAfter(now);
    }

    String getEmail() {
        return email;
    }

    Role getRole() {
        return role;
    }

    Instant getCreatedAt() {
        return createdAt;
    }

    Instant getExpiresAt() {
        return expiresAt;
    }
}
