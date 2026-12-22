package com.carservice.vehicle;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface VehicleRepository extends Repository<Vehicle, UUID> {

    Vehicle saveAndFlush(Vehicle vehicle);

    void delete(Vehicle vehicle);

    Optional<Vehicle> findById(UUID id);

    Page<Vehicle> findAll(Specification<Vehicle> filter, Pageable page);

    /** Keeps the vehicle from being deleted until this transaction is over. */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select v from Vehicle v where v.id = :id")
    Optional<Vehicle> findAndLockShared(UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select v from Vehicle v where v.id = :id")
    Optional<Vehicle> findAndLock(UUID id);
}
