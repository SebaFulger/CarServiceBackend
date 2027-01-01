package com.carservice.appointment;

import com.carservice.user.User;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface AppointmentRepository extends Repository<Appointment, UUID> {

    Appointment saveAndFlush(Appointment appointment);

    boolean existsById(UUID id);

    /** The last lock of a transaction, after the mechanic and the vehicle. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Appointment a where a.id = :id")
    Optional<Appointment> findAndLock(UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Appointment a where a.serviceRecordId = :serviceRecordId")
    Optional<Appointment> findAndLockByServiceRecord(UUID serviceRecordId);

    @Query("""
            select new com.carservice.appointment.AnnouncedVisit(
                a.id, a.status, a.vehicleId, a.customerId, a.startsAt, a.announcedStartsAt)
            from Appointment a where a.id = :id""")
    Optional<AnnouncedVisit> findAnnounced(UUID id);

    @Modifying
    @Query("update Appointment a set a.announcedStartsAt = :startsAt where a.id = :id")
    void setAnnounced(UUID id, @Nullable Instant startsAt);

    @Query("select a.customerId from Appointment a where a.id = :id")
    Optional<UUID> findCustomer(UUID id);

    @Query(ROWS + " where a.id = :id")
    Optional<AppointmentRow> findRow(UUID id);

    /** Of the days between two moments, by start. A filter that is null leaves nothing out. */
    @Query(ROWS + """
             where a.startsAt >= :from and a.startsAt < :to
               and a.mechanicId is not distinct from coalesce(:mechanicId, a.mechanicId)
               and a.vehicleId is not distinct from coalesce(:vehicleId, a.vehicleId)
            order by a.startsAt, a.id""")
    List<AppointmentRow> findRows(
            Instant from, Instant to, @Nullable UUID mechanicId, @Nullable UUID vehicleId, Limit limit);

    /** @param mechanicId null for an appointment of anybody, or of nobody yet */
    @Query("""
            select count(a) > 0 from Appointment a
            where a.startsAt >= :from and a.startsAt < :to and a.status in (REQUESTED, CONFIRMED, IN_SHOP)
              and a.mechanicId is not distinct from coalesce(:mechanicId, a.mechanicId)""")
    boolean existsToDo(Instant from, Instant to, @Nullable UUID mechanicId);

    /** By start. Those the customer has made, also with a vehicle they have sold since. */
    @Query("select a.id from Appointment a where a.customerId = :customerId order by a.startsAt, a.id")
    List<UUID> findIdsOfCustomer(UUID customerId, Limit limit);

    /** By start. Without those that are gone. */
    @Query(ROWS + " where a.id in :ids order by a.startsAt, a.id")
    List<AppointmentRow> findRows(Collection<UUID> ids);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query(BUSY + "a.id = :id) order by u.id")
    List<User> lockMechanicsOf(UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query(BUSY + "a.serviceRecordId = :serviceRecordId) order by u.id")
    List<User> lockMechanicsOfServiceRecord(UUID serviceRecordId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query(BUSY + "a.vehicleId = :vehicleId) order by u.id")
    List<User> lockMechanicsOfVehicle(UUID vehicleId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query(BUSY + """
            (a.customerId = :customerId
             or a.vehicleId in (select v.id from Vehicle v where v.customerId = :customerId))) order by u.id""")
    List<User> lockMechanicsOfCustomer(UUID customerId);

    @Modifying
    @Query("""
            update versioned Appointment a set a.mechanicId = null, a.updatedAt = :now
            where a.mechanicId = :mechanicId and a.startsAt > :now""")
    void takeFutureOnesFrom(UUID mechanicId, Instant now);

    /** The next ones first. */
    @Query("""
            select a.id from Appointment a
            where a.vehicleId = :vehicleId and a.customerId is not distinct from :customerId and a.startsAt > :now
            order by a.startsAt, a.id""")
    List<UUID> findComing(UUID vehicleId, @Nullable UUID customerId, Instant now, Limit limit);

    @Modifying
    @Query("""
            update versioned Appointment a set a.customerId = :to, a.announcedStartsAt = null, a.updatedAt = :now
            where a.vehicleId = :vehicleId and a.customerId is not distinct from :from""")
    void replaceCustomer(UUID vehicleId, @Nullable UUID from, @Nullable UUID to, Instant now);

    @Modifying
    @Query("""
            update versioned Appointment a set a.serviceRecordId = null, a.updatedAt = :now
            where a.serviceRecordId = :serviceRecordId""")
    void forgetServiceRecord(UUID serviceRecordId, Instant now);

    @Modifying
    @Query("""
            update Appointment a set a.contactName = null, a.contactPhone = null
            where a.vehicleId = :vehicleId and a.contactName is not null""")
    void forgetContactsOfVehicle(UUID vehicleId);

    @Modifying
    @Query("delete from Appointment a where a.vehicleId = :vehicleId")
    void deleteAllOfVehicle(UUID vehicleId);

    /** Without a vehicle the note is where people write who it is, and no erasure finds it. */
    @Modifying
    @Query("""
            update versioned Appointment a
               set a.contactName = null, a.contactPhone = null,
                   a.notes = case when a.vehicleId is null then null else a.notes end
            where a.endsAt < :before
              and (a.contactName is not null or a.contactPhone is not null or a.vehicleId is null and a.notes is not null)""")
    int forgetContactsBefore(Instant before);

    String ROWS = """
            select new com.carservice.appointment.AppointmentRow(a, v, c, u)
            from Appointment a
                 left join Vehicle v on v.id = a.vehicleId
                 left join Customer c on c.id = a.customerId
                 left join User u on u.id = a.mechanicId""";

    /** Whoever is busy with some appointments. In one order, because several can be locked. */
    String BUSY = """
            select u from User u where u.id in (
                select a.mechanicId from Appointment a where a.status in (CONFIRMED, IN_SHOP) and\s""";
}
