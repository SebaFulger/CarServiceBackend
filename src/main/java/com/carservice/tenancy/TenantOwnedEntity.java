package com.carservice.tenancy;

import jakarta.persistence.Column;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import java.util.UUID;
import org.hibernate.annotations.TenantId;
import org.hibernate.annotations.UuidGenerator;

/**
 * Base of every entity that belongs to a shop. Hibernate fills in the shop and filters by it, so repositories and
 * services never mention it.
 */
@MappedSuperclass
public abstract class TenantOwnedEntity {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    @TenantId
    @Column(nullable = false, updatable = false)
    private UUID shopId;

    public UUID getId() {
        return id;
    }

    public UUID getShopId() {
        return shopId;
    }
}
