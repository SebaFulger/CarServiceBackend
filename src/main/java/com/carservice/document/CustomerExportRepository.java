package com.carservice.document;

import com.carservice.servicerecord.ServiceRecordItem;
import com.carservice.vehicle.Vehicle;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/**
 * What belongs to a customer: the vehicles they own now with all of theirs, and work they brought other vehicles in for.
 * First the ids, and then the rows, some at a time and in the same order. The customer is asked for again with the rows,
 * because a vehicle can be sold in between.
 */
interface CustomerExportRepository extends Repository<Vehicle, UUID> {

    @Query("select v.id from Vehicle v where v.customerId = :customerId order by v.licensePlate, v.id")
    List<UUID> findVehicles(UUID customerId, Limit limit);

    /** Newest first. */
    @Query("select r.id " + WORK + " order by r.serviceDate desc, r.id desc")
    List<UUID> findWork(UUID customerId, Limit limit);

    @Query("select a.id " + ATTACHMENTS + " order by a.createdAt, a.id")
    List<UUID> findAttachments(UUID customerId, Limit limit);

    @Query("""
            select v from Vehicle v where v.customerId = :customerId and v.id in :ids
            order by v.licensePlate, v.id""")
    List<Vehicle> readVehicles(UUID customerId, Collection<UUID> ids);

    /** The customer is there only if it is this one. */
    @Query("""
            select new com.carservice.servicerecord.ServiceRecordItem(
                r.id, v.id, v.licensePlate, v.brand, v.model, c.id, c.name, c.phone, u.id, u.fullName, r.serviceDate,
                r.mileageKm, r.description, r.status, r.warrantyNote, r.total, r.createdAt, r.updatedAt, r.version)
            from ServiceRecord r
                 join Vehicle v on v.id = r.vehicleId
                 join User u on u.id = r.mechanicId
                 left join Customer c on c.id = r.customerId and c.id = :customerId
            where (v.customerId = :customerId or r.customerId = :customerId) and r.id in :ids
            order by r.serviceDate desc, r.id desc""")
    List<ServiceRecordItem> readWork(UUID customerId, Collection<UUID> ids);

    @Query("""
            select new com.carservice.document.ExportedAttachmentResponse(
                a.vehicleId, a.serviceRecordId, a.fileName, a.contentType, a.sizeBytes, a.createdAt)
            """ + ATTACHMENTS + " and a.id in :ids order by a.createdAt, a.id")
    List<ExportedAttachmentResponse> readAttachments(UUID customerId, Collection<UUID> ids);

    String WORK = """
            from ServiceRecord r
                 join Vehicle v on v.id = r.vehicleId
            where (v.customerId = :customerId or r.customerId = :customerId)
            """;

    String ATTACHMENTS = """
            from Attachment a
                 join Vehicle v on v.id = a.vehicleId
                 left join ServiceRecord r on r.id = a.serviceRecordId
            where (v.customerId = :customerId or r.customerId = :customerId)
            """;
}
