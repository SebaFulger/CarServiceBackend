package com.carservice.legal;

import com.carservice.tenancy.TenantOwnedEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** That an owner has accepted a version of the terms and the processing agreement for the shop. Never changed. */
@Entity
@Table(name = "terms_acceptances")
class TermsAcceptance extends TenantOwnedEntity {

    private UUID userId;
    private LocalDate version;
    private Instant acceptedAt;

    protected TermsAcceptance() {}

    TermsAcceptance(UUID userId, LocalDate version, Instant acceptedAt) {
        this.userId = userId;
        this.version = version;
        this.acceptedAt = acceptedAt;
    }
}
