package com.carservice.offline;

import com.carservice.servicerecord.ServiceRecordItem;
import com.carservice.vehicle.Vehicle;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/**
 * What a phone keeps: first the ids, and then the rows, some at a time and in the same order.
 *
 * <p>The sums say whether anything has changed. Each row gives a number that is made of its id and whatever can change in
 * it, and the database puts them together in any order. Two equal sums with different rows are as likely as guessing one
 * number out of 2^64.
 */
interface OfflineCopyRepository extends Repository<Vehicle, UUID> {

    @Query("select " + SUM_OF + """
            concat(cast(v.id as string), ' ', cast(v.version as string)), 0L)) from Vehicle v""")
    Long sumUpVehicles();

    @Query("select " + SUM_OF + """
            concat(cast(c.id as string), ' ', cast(c.version as string)), 0L)) from Customer c""")
    Long sumUpCustomers();

    /** The customer of a job can change without its version, see ServiceRecordRepository.replaceCustomer. */
    @Query("select " + SUM_OF + """
            concat(cast(r.id as string), ' ', cast(r.version as string), ' ',
                   coalesce(cast(r.customerId as string), '')), 0L)) """ + WORK)
    Long sumUpWork(LocalDate from);

    @Query("select " + SUM_OF + """
            concat(cast(t.id as string), ' ', cast(t.version as string)), 0L)) from JobTemplate t""")
    Long sumUpTemplates();

    @Query("select " + SUM_OF + """
            concat(cast(a.id as string), ' ', cast(a.version as string)), 0L)) """ + APPOINTMENTS)
    Long sumUpAppointments(Instant from, Instant to);

    /** Only what the copy shows of a colleague. A new password is no reason to send it again. */
    @Query("select " + SUM_OF + "concat(cast(u.id as string), ' ', u.fullName), 0L)) from User u")
    Long sumUpNames();

    /** Changed last first. */
    @Query("select v.id from Vehicle v order by v.updatedAt desc, v.id desc")
    List<UUID> findVehicles(Limit limit);

    /** Newest first. */
    @Query("select r.id " + WORK + " order by r.serviceDate desc, r.id desc")
    List<UUID> findWork(LocalDate from, Limit limit);

    @Query("select t.id from JobTemplate t order by t.name, t.id")
    List<UUID> findTemplates(Limit limit);

    /** The next one first. */
    @Query("select a.id " + APPOINTMENTS + " order by a.startsAt, a.id")
    List<UUID> findAppointments(Instant from, Instant to, Limit limit);

    @Query("""
            select new com.carservice.offline.VehicleOfOwner(v, c)
            from Vehicle v left join Customer c on c.id = v.customerId
            where v.id in :ids order by v.updatedAt desc, v.id desc""")
    List<VehicleOfOwner> readVehicles(Collection<UUID> ids);

    @Query("""
            select new com.carservice.servicerecord.ServiceRecordItem(
                r.id, v.id, v.licensePlate, v.brand, v.model, c.id, c.name, c.phone, u.id, u.fullName, r.serviceDate,
                r.mileageKm, r.description, r.status, r.warrantyNote, r.total, r.createdAt, r.updatedAt, r.version)
            from ServiceRecord r
                 join Vehicle v on v.id = r.vehicleId
                 join User u on u.id = r.mechanicId
                 left join Customer c on c.id = r.customerId
            where r.id in :ids order by r.serviceDate desc, r.id desc""")
    List<ServiceRecordItem> readWork(Collection<UUID> ids);

    String SUM_OF = "function('bit_xor' as Long, function('hashtextextended' as Long, ";

    String WORK = " from ServiceRecord r where r.status in (DRAFT, IN_PROGRESS) or r.serviceDate >= :from";

    String APPOINTMENTS = " from Appointment a where a.startsAt >= :from and a.startsAt < :to";
}
