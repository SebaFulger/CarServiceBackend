package com.carservice.document;

import com.carservice.vehicle.Vehicle;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/** What reports are made of. */
interface ReportRepository extends Repository<Vehicle, UUID> {

    @Query("""
            select new com.carservice.document.Report$Car(
                v.licensePlate, v.vin, v.brand, v.model, v.year, v.engine, v.fuel, v.mileageKm)
            from Vehicle v where v.id = :id""")
    Optional<Report.Car> findCar(UUID id);

    /** Of today. */
    @Query("""
            select new com.carservice.document.Report$Owner(c.name, c.phone)
            from Vehicle v join Customer c on c.id = v.customerId where v.id = :vehicleId""")
    Optional<Report.Owner> findOwner(UUID vehicleId);

    /** Who brought the vehicle in for this job. */
    @Query("""
            select new com.carservice.document.Report$Owner(c.name, c.phone)
            from ServiceRecord r join Customer c on c.id = r.customerId where r.id = :serviceRecordId""")
    Optional<Report.Owner> findOwnerAt(UUID serviceRecordId);

    @Query(JOB + "where r.id = :id")
    Optional<ReportJob> findJob(UUID id);

    /** Newest first. */
    @Query(JOB + """
            where r.vehicleId = :vehicleId and r.status in (DONE, INVOICED)
            order by r.serviceDate desc, r.id desc""")
    List<ReportJob> findFinishedJobs(UUID vehicleId, Limit limit);

    @Query("""
            select new com.carservice.document.ReportLine(
                l.serviceRecordId, l.kind, l.description, l.quantity, l.unitPrice, l.lineTotal)
            from WorkLine l where l.serviceRecordId in :serviceRecordIds order by l.serviceRecordId, l.position""")
    List<ReportLine> findLines(Collection<UUID> serviceRecordIds);

    String JOB = """
            select new com.carservice.document.ReportJob(
                r.id, r.vehicleId, r.serviceDate, r.mileageKm, u.fullName, r.description, r.status, r.warrantyNote, r.total)
            from ServiceRecord r join User u on u.id = r.mechanicId
            """;
}
