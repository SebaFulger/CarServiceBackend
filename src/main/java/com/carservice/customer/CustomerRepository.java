package com.carservice.customer;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface CustomerRepository extends Repository<Customer, UUID> {

    Customer saveAndFlush(Customer customer);

    Optional<Customer> findById(UUID id);

    Page<Customer> findAll(Specification<Customer> filter, Pageable page);

    /** Keeps the customer as they are until this transaction is over. Lock the customer first, then the vehicle. */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select c from Customer c where c.id = :id")
    Optional<Customer> findAndLockShared(UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Customer c where c.id = :id")
    Optional<Customer> findAndLock(UUID id);

    /**
     * Leaves out customers without a vehicle. This package lies below the one that owns vehicles, so the query names
     * the entity and the code does not use it.
     */
    @Query("""
            select new com.carservice.customer.OwnedVehicles(v.customerId, count(v))
            from Vehicle v
            where v.customerId in :customerIds
            group by v.customerId""")
    List<OwnedVehicles> countVehicles(Collection<UUID> customerIds);
}
