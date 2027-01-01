package com.carservice.message;

import com.carservice.vehicle.Vehicle;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/**
 * What is due between two days, both of which count, the earliest first. One query for each kind: together they are several
 * times as fast as one query for all (ADR 0027). Vehicles without a customer, or with an archived one, are left out, since
 * there is nobody to tell.
 *
 * <p>In all of them {@code vehicleId} is null for every vehicle, and {@code onlyReachable} leaves out customers who get no
 * messages. {@code withSms} says whether this server sends any.
 */
interface DueRepository extends Repository<Vehicle, UUID> {

    @Query("""
            select new com.carservice.message.DueItem(
                v.id, c.id, com.carservice.message.MessageKind.INSPECTION, v.inspectionExpiresOn)
            """ + OF_CUSTOMERS
            + "where v.inspectionExpiresOn between :from and :to" + CHOSEN + "order by v.inspectionExpiresOn, v.id")
    List<DueItem> findInspections(
            LocalDate from,
            LocalDate to,
            @Nullable UUID vehicleId,
            boolean onlyReachable,
            boolean withSms,
            Limit limit);

    @Query("""
            select new com.carservice.message.DueItem(
                v.id, c.id, com.carservice.message.MessageKind.INSURANCE, v.insuranceExpiresOn)
            """ + OF_CUSTOMERS
            + "where v.insuranceExpiresOn between :from and :to" + CHOSEN + "order by v.insuranceExpiresOn, v.id")
    List<DueItem> findInsurances(
            LocalDate from,
            LocalDate to,
            @Nullable UUID vehicleId,
            boolean onlyReachable,
            boolean withSms,
            Limit limit);

    @Query("""
            select new com.carservice.message.DueItem(
                v.id, c.id, com.carservice.message.MessageKind.ROAD_TAX, v.roadTaxExpiresOn)
            """ + OF_CUSTOMERS
            + "where v.roadTaxExpiresOn between :from and :to" + CHOSEN + "order by v.roadTaxExpiresOn, v.id")
    List<DueItem> findRoadTaxes(
            LocalDate from,
            LocalDate to,
            @Nullable UUID vehicleId,
            boolean onlyReachable,
            boolean withSms,
            Limit limit);

    @Query("""
            select new com.carservice.message.DueItem(
                v.id, c.id, r.dueOn, r.nextDueOn, r.nextDueKm, t.id, t.name, r.lastDoneOn)
            """ + OF_CUSTOMERS + """
            join MaintenanceRule r on r.vehicleId = v.id
            join JobTemplate t on t.id = r.jobTemplateId
            where r.dueOn between :from and :to""" + CHOSEN + "order by r.dueOn, t.name, r.id")
    List<DueItem> findMaintenance(
            LocalDate from,
            LocalDate to,
            @Nullable UUID vehicleId,
            boolean onlyReachable,
            boolean withSms,
            Limit limit);

    /** Confirmed ones that begin between two moments. */
    @Query("select new com.carservice.message.ComingVisit(a.id, v.id, c.id, a.startsAt) " + """
            from Appointment a
                 join Vehicle v on v.id = a.vehicleId
                 join Customer c on c.id = a.customerId and c.archivedAt is null
            where a.status = CONFIRMED and a.startsAt > :after and a.startsAt < :before
              and (:onlyReachable = false or""" + REACHABLE
            + ") order by a.startsAt, a.id")
    List<ComingVisit> findVisits(Instant after, Instant before, boolean onlyReachable, boolean withSms, Limit limit);

    @Query("""
            select new com.carservice.message.DueVehicleRow(
                v.id, v.licensePlate, v.brand, v.model, v.mileageKm, c.id, c.name, c.phone)
            """ + OF_CUSTOMERS + "where v.id in :ids")
    List<DueVehicleRow> read(Collection<UUID> ids);

    String OF_CUSTOMERS = "from Vehicle v join Customer c on c.id = v.customerId and c.archivedAt is null ";

    /** The same as {@link Reach#isWorthTrying}. Whoever is left out stays on the list of whom to call. */
    String REACHABLE = """
             c.emailConsentAt is not null and c.email is not null
             and not exists (select 1 from CustomerMessage f
                             where function('mailbox_key', f.recipient) = function('mailbox_key', c.email) and f.reason = ADDRESS_REFUSED)
             or :withSms = true and c.smsConsentAt is not null and c.phone is not null
            """;

    /**
     * With all vehicles nothing is left of the first condition when PostgreSQL plans. A coalesce would stay, and with it the
     * search took four times as long.
     */
    String CHOSEN = " and (:vehicleId is null or v.id = :vehicleId) and (:onlyReachable = false or" + REACHABLE + ") ";
}
