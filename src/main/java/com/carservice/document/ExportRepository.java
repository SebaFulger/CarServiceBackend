package com.carservice.document;

import com.carservice.vehicle.Vehicle;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/** Of each file first the ids in order, and then the rows, some at a time and in no order. */
interface ExportRepository extends Repository<Vehicle, UUID> {

    /** Archived ones too. */
    @Query("select c.id from Customer c order by c.name, c.id")
    List<UUID> findCustomers(Limit limit);

    @Query("select v.id from Vehicle v order by v.licensePlate, v.id")
    List<UUID> findVehicles(Limit limit);

    /** Newest first. */
    @Query("""
            select r.id from ServiceRecord r
            where (cast(:from as LocalDate) is null or r.serviceDate >= :from)
              and (cast(:to as LocalDate) is null or r.serviceDate <= :to)
            order by r.serviceDate desc, r.id desc""")
    List<UUID> findServiceRecords(@Nullable LocalDate from, @Nullable LocalDate to, Limit limit);

    @Query("""
            select new com.carservice.document.CustomerRow(
                c.id, c.name, c.phone, c.email, c.address, c.preferredChannel, c.smsConsentAt, c.emailConsentAt,
                c.marketingConsentAt, c.notes, c.createdAt, c.archivedAt)
            from Customer c where c.id in :ids""")
    List<CustomerRow> readCustomers(Collection<UUID> ids);

    @Query("""
            select new com.carservice.document.VehicleRow(
                v.id, v.licensePlate, v.vin, v.brand, v.model, v.year, v.engine, v.fuel, v.colour, v.mileageKm,
                v.inspectionExpiresOn, v.insuranceExpiresOn, v.roadTaxExpiresOn, c.name, c.phone, v.notes, v.createdAt)
            from Vehicle v left join Customer c on c.id = v.customerId where v.id in :ids""")
    List<VehicleRow> readVehicles(Collection<UUID> ids);

    /** Names colleagues who have left, too. */
    @Query("""
            select new com.carservice.document.ServiceRecordRow(
                r.id, r.serviceDate, v.licensePlate, v.brand, v.model, c.name, u.fullName, r.mileageKm, r.description,
                r.status, r.warrantyNote, r.total, s.currency)
            from ServiceRecord r
                 join Vehicle v on v.id = r.vehicleId
                 join User u on u.id = r.mechanicId
                 join Shop s on s.id = r.shopId
                 left join Customer c on c.id = r.customerId
            where r.id in :ids""")
    List<ServiceRecordRow> readServiceRecords(Collection<UUID> ids);
}
