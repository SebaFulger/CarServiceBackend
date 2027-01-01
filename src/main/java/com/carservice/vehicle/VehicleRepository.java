package com.carservice.vehicle;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface VehicleRepository extends Repository<Vehicle, UUID> {

    Vehicle saveAndFlush(Vehicle vehicle);

    void delete(Vehicle vehicle);

    Optional<Vehicle> findById(UUID id);

    Optional<Vehicle> findByVin(String vin);

    /** Whatever happens to a vehicle or to work on it takes turns, so that each sees what the one before has done. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select v from Vehicle v where v.id = :id")
    Optional<Vehicle> findAndLock(UUID id);
}
