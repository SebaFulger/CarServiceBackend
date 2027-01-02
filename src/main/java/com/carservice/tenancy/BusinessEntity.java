package com.carservice.tenancy;

import com.carservice.common.Versioned;
import jakarta.persistence.Column;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.Version;
import java.time.Instant;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/** Base of the rows people work with: dated, and versioned so that nobody overwrites a change they have not seen. */
@MappedSuperclass
@EntityListeners(AuditingEntityListener.class)
public abstract class BusinessEntity extends TenantOwnedEntity implements Versioned {

    @CreatedDate
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(nullable = false)
    private Instant updatedAt;

    @Version
    private Integer version;

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    /** For a change that is only in rows which belong to this one. Without it the version would stay as it is. */
    protected void touch(Instant now) {
        this.updatedAt = now;
    }

    @Override
    public Integer getVersion() {
        return version;
    }
}
