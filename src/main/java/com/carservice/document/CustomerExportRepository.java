package com.carservice.document;

import com.carservice.servicerecord.ServiceRecordItem;
import com.carservice.vehicle.Vehicle;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/** What belongs to a customer: the vehicles they own now with all of theirs, and work they brought other vehicles in for. */
interface CustomerExportRepository extends Repository<Vehicle, UUID> {

    @Query("select v from Vehicle v where v.customerId = :customerId order by v.licensePlate, v.id")
    List<Vehicle> findVehicles(UUID customerId, Limit limit);

    /** Newest first. The customer is there only if it is this one. */
    @Query("""
            select new com.carservice.servicerecord.ServiceRecordItem(
                r.id, v.id, v.licensePlate, v.brand, v.model, c.id, c.name, c.phone, u.id, u.fullName, r.serviceDate,
                r.mileageKm, r.description, r.status, r.warrantyNote, r.total, r.createdAt, r.updatedAt, r.version)
            from ServiceRecord r
                 join Vehicle v on v.id = r.vehicleId
                 join User u on u.id = r.mechanicId
                 left join Customer c on c.id = r.customerId and c.id = :customerId
            where v.customerId = :customerId or r.customerId = :customerId
            order by r.serviceDate desc, r.id desc""")
    List<ServiceRecordItem> findWork(UUID customerId, Limit limit);

    @Query("""
            select new com.carservice.document.ReportLine(
                l.serviceRecordId, l.kind, l.description, l.quantity, l.unitPrice, l.lineTotal)
            from WorkLine l
                 join ServiceRecord r on r.id = l.serviceRecordId
                 join Vehicle v on v.id = r.vehicleId
            where v.customerId = :customerId or r.customerId = :customerId
            order by l.serviceRecordId, l.position""")
    List<ReportLine> findLines(UUID customerId);

    @Query("""
            select new com.carservice.document.ExportedAttachmentResponse(
                a.vehicleId, a.serviceRecordId, a.fileName, a.contentType, a.sizeBytes, a.createdAt)
            from Attachment a
                 join Vehicle v on v.id = a.vehicleId
                 left join ServiceRecord r on r.id = a.serviceRecordId
            where v.customerId = :customerId or r.customerId = :customerId
            order by a.createdAt, a.id""")
    List<ExportedAttachmentResponse> findAttachments(UUID customerId, Limit limit);
}
