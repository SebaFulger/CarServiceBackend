package com.carservice.servicerecord;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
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

    /** Leaves the version alone: nobody edits the customer of a record, so nobody can overwrite the new one. */
    @Modifying
    @Query("""
            update ServiceRecord r set r.customerId = :to
            where r.vehicleId = :vehicleId and r.customerId is not distinct from :from""")
    void replaceCustomer(UUID vehicleId, @Nullable UUID from, @Nullable UUID to);

    @Modifying
    @Query("delete from ServiceRecord r where r.vehicleId = :vehicleId")
    void deleteAllOfVehicle(UUID vehicleId);
}
