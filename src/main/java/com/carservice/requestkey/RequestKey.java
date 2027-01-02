package com.carservice.requestkey;

import com.carservice.tenancy.TenantOwnedEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** A request that a client may send twice, with the id of what it has made. */
@Entity
@Table(name = "request_keys")
class RequestKey extends TenantOwnedEntity {

    private UUID key;

    @Enumerated(EnumType.STRING)
    private KeyedOperation operation;

    private UUID result;
    private Instant createdAt;

    protected RequestKey() {}

    KeyedOperation getOperation() {
        return operation;
    }

    UUID getResult() {
        return result;
    }
}
