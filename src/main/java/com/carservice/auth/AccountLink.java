package com.carservice.auth;

import com.carservice.tenancy.TenantOwnedEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** An open link of a user, of which the email has the token and this row the hash. Without a hash it is not sent yet. */
@Entity
@Table(name = "account_links")
class AccountLink extends TenantOwnedEntity {

    private UUID userId;

    @Enumerated(EnumType.STRING)
    private AccountLinkKind kind;

    private String newEmail;
    private String tokenHash;
    private Instant createdAt;
    private Instant expiresAt;

    protected AccountLink() {}

    AccountLink(UUID userId, AccountLinkKind kind, @Nullable String newEmail, Instant createdAt, Instant expiresAt) {
        this.userId = userId;
        this.kind = kind;
        this.newEmail = newEmail;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    /** Replaces the token of an earlier attempt to send the email. */
    void giveToken(String tokenHash, Instant expiresAt) {
        this.tokenHash = tokenHash;
        this.expiresAt = expiresAt;
    }

    @Nullable
    String getNewEmail() {
        return newEmail;
    }
}
