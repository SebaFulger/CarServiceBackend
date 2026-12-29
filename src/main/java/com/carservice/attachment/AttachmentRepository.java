package com.carservice.attachment;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface AttachmentRepository extends Repository<Attachment, UUID> {

    Attachment saveAndFlush(Attachment attachment);

    @Query("select a.vehicleId from Attachment a where a.id = :id")
    Optional<UUID> findVehicleId(UUID id);

    /** So that a second deletion waits and then finds nothing. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Attachment a where a.id = :id")
    Optional<Attachment> findAndLock(UUID id);

    @Query(ITEM + "where a.id = :id")
    AttachmentItem getItem(UUID id);

    /** Newest first. The vehicle has to be there: the release before this one deletes it and leaves its files. */
    @Query(
            value = ITEM + "join Vehicle v on v.id = a.vehicleId " + MATCHING + "order by a.createdAt desc, a.id desc",
            countQuery = "select count(a) from Attachment a join Vehicle v on v.id = a.vehicleId " + MATCHING)
    Page<AttachmentItem> findItems(UUID vehicleId, @Nullable UUID serviceRecordId, Pageable page);

    @Query("select coalesce(sum(a.sizeBytes), 0) from Attachment a")
    long sumSizeBytes();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Attachment a where a.vehicleId = :vehicleId order by a.id")
    List<Attachment> findAndLockAllOfVehicle(UUID vehicleId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Attachment a where a.serviceRecordId = :serviceRecordId order by a.id")
    List<Attachment> findAndLockAllOfRecord(UUID serviceRecordId);

    @Modifying
    @Query("delete from Attachment a where a in :attachments")
    void deleteAll(List<Attachment> attachments);

    String ITEM = """
            select new com.carservice.attachment.AttachmentItem(
                a.id, a.shopId, a.vehicleId, a.serviceRecordId, a.kind, a.fileName, a.contentType, a.sizeBytes,
                u.id, u.fullName, a.createdAt)
            from Attachment a join User u on u.id = a.uploadedBy
            """;

    String MATCHING = """
            where a.vehicleId = :vehicleId and (:serviceRecordId is null or a.serviceRecordId = :serviceRecordId)
            """;
}
