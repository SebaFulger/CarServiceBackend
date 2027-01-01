package com.carservice.erasure;

import com.carservice.tenancy.TenantOwnedEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/** A vehicle as an erasure sees it: also one that the shop has deleted, which goes with its customer all the same. */
@Entity
@Immutable
@Table(name = "vehicles")
class ErasableVehicle extends TenantOwnedEntity {

    private UUID customerId;

    protected ErasableVehicle() {}
}
