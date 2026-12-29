package com.carservice.tenancy;

import jakarta.persistence.Column;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import java.util.UUID;
import org.hibernate.annotations.TenantId;

/**
 * Base of every entity that belongs to a shop. Hibernate fills in the shop and filters by it, so repositories and
 * services never mention it.
 */
@MappedSuperclass
public abstract class TenantOwnedEntity {

    @Id
    @NewId
    private UUID id;

    @TenantId
    @Column(nullable = false, updatable = false)
    private UUID shopId;

    protected TenantOwnedEntity() {}

    /** For a row whose id something else already has, such as the key of a file. */
    protected TenantOwnedEntity(UUID id) {
        this.id = id;
    }

    public UUID getId() {
        return id;
    }

    public UUID getShopId() {
        return shopId;
    }
}
