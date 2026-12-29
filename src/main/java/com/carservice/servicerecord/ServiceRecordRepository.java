package com.carservice.servicerecord;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface ServiceRecordRepository extends Repository<ServiceRecord, UUID> {

    ServiceRecord saveAndFlush(ServiceRecord record);

    void delete(ServiceRecord record);

    Optional<ServiceRecord> findById(UUID id);

    @Query("select r.vehicleId from ServiceRecord r where r.id = :id")
    Optional<UUID> findVehicleId(UUID id);

    /** The newest work on a vehicle. */
    Optional<ServiceRecord> findFirstByVehicleIdOrderByServiceDateDescIdDesc(UUID vehicleId);

    /** Whether the shop has any work. */
    boolean existsBy();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from ServiceRecord r where r.id = :id")
    Optional<ServiceRecord> findAndLock(UUID id);

    @Modifying
    @Query("delete from ServiceRecord r where r.vehicleId = :vehicleId")
    void deleteAllOfVehicle(UUID vehicleId);
}
