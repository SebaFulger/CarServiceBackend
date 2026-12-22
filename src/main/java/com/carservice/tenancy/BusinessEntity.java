package com.carservice.tenancy;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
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
public abstract class BusinessEntity extends TenantOwnedEntity {

    @CreatedDate
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(nullable = false)
    private Instant updatedAt;

    @Version
    private Integer version;

    /** For an update based on a version the client has read earlier. */
    public void requireVersion(int basedOn) {
        if (version != basedOn) {
            throw new ApiException(ErrorCode.STALE_VERSION);
        }
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Integer getVersion() {
        return version;
    }
}
