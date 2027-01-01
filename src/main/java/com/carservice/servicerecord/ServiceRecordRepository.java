package com.carservice.servicerecord;

import com.carservice.maintenance.Reading;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface ServiceRecordRepository extends Repository<ServiceRecord, UUID> {

    ServiceRecord saveAndFlush(ServiceRecord record);

    void delete(ServiceRecord record);

    Optional<ServiceRecord> findById(UUID id);

    @Query("select r.vehicleId from ServiceRecord r where r.id = :id")
    Optional<UUID> findVehicleId(UUID id);

    /**
     * Whether other work on the vehicle was done later. Of work on the same day, what was entered last counts as later.
     * The work in question is still there with the day it had before.
     *
     * @param id of the work in question, null if it is new
     */
    @Query("""
            select count(r) > 0 from ServiceRecord r
            where r.vehicleId = :vehicleId and r.id is distinct from :id
              and (r.serviceDate > :day or r.serviceDate = :day and r.id > :id)""")
    boolean existsAfter(UUID vehicleId, LocalDate day, @Nullable UUID id);

    /** Of other work on the vehicle, the last that was entered for the nearest earlier day. */
    @Query("""
            select r.mileageKm from ServiceRecord r
            where r.vehicleId = :vehicleId and r.serviceDate < :day and r.id is distinct from :id
            order by r.serviceDate desc, r.id desc limit 1""")
    Optional<Integer> findMileageBefore(UUID vehicleId, LocalDate day, @Nullable UUID id);

    /** Of other work on the vehicle, the first that was entered for the nearest later day. */
    @Query("""
            select r.mileageKm from ServiceRecord r
            where r.vehicleId = :vehicleId and r.serviceDate > :day and r.id is distinct from :id
            order by r.serviceDate, r.id limit 1""")
    Optional<Integer> findMileageAfter(UUID vehicleId, LocalDate day, @Nullable UUID id);

    /** The newest first. */
    @Query("""
            select new com.carservice.maintenance.Reading(r.serviceDate, r.mileageKm) from ServiceRecord r
            where r.vehicleId = :vehicleId order by r.serviceDate desc, r.id desc""")
    List<Reading> findReadings(UUID vehicleId, Limit limit);

    /** Whether a bill names this customer for work on the vehicle. */
    @Query("""
            select count(r) > 0 from ServiceRecord r
            where r.vehicleId = :vehicleId and r.customerId is not distinct from :customerId and r.status = INVOICED""")
    boolean existsInvoiced(UUID vehicleId, @Nullable UUID customerId);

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
