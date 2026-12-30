package com.carservice.attachment;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.paging.PageResponse;
import com.carservice.requestkey.KeyedOperation;
import com.carservice.requestkey.RequestKeys;
import com.carservice.servicerecord.ServiceRecordDeleted;
import com.carservice.servicerecord.ServiceRecordRepository;
import com.carservice.shop.ShopRepository;
import com.carservice.storage.FileStorage;
import com.carservice.storage.StoredFile;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import com.carservice.vehicle.VehicleDeleted;
import com.carservice.vehicle.VehicleRepository;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class AttachmentService {

    private final AttachmentRepository attachments;
    private final VehicleRepository vehicles;
    private final ServiceRecordRepository records;
    private final ShopRepository shops;
    private final FileStorage files;
    private final AttachmentProperties settings;
    private final RequestKeys requestKeys;
    private final AuditLog auditLog;
    private final Clock clock;

    AttachmentService(
            AttachmentRepository attachments,
            VehicleRepository vehicles,
            ServiceRecordRepository records,
            ShopRepository shops,
            FileStorage files,
            AttachmentProperties settings,
            RequestKeys requestKeys,
            AuditLog auditLog,
            Clock clock) {
        this.attachments = attachments;
        this.vehicles = vehicles;
        this.records = records;
        this.shops = shops;
        this.files = files;
        this.settings = settings;
        this.requestKeys = requestKeys;
        this.auditLog = auditLog;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    PageResponse<AttachmentResponse> list(UUID vehicleId, @Nullable UUID serviceRecordId, Pageable page) {
        return PageResponse.from(
                attachments.findItems(vehicleId, serviceRecordId, page).map(this::withAddress));
    }

    /** Before the file is scanned and stored, which would be in vain. */
    @Transactional(readOnly = true)
    void requirePlaceFor(NewAttachment wanted, int sizeBytes) {
        vehicles.findById(wanted.vehicleId()).orElseThrow(() -> new ApiException(ErrorCode.VEHICLE_NOT_FOUND));
        if (wanted.serviceRecordId() != null) {
            records.findVehicleId(wanted.serviceRecordId())
                    .filter(wanted.vehicleId()::equals)
                    .orElseThrow(() -> new ApiException(ErrorCode.SERVICE_RECORD_NOT_FOUND));
        }
        requireRoom(sizeBytes);
    }

    /**
     * Files of one shop take turns, or two at once could each fit and be too much together. Vehicle and work are locked
     * as whoever deletes them does, so that no file outlives them.
     */
    @Transactional
    AttachmentResponse add(SignedInUser me, @Nullable UUID requestKey, AttachmentDetails details, StoredFile file) {
        return get(requestKeys.once(me, requestKey, KeyedOperation.UPLOAD_ATTACHMENT, () -> add(me, details, file)));
    }

    private UUID add(SignedInUser me, AttachmentDetails details, StoredFile file) {
        shops.findAndLock(me.shopId()).orElseThrow();
        vehicles.findAndLock(details.vehicleId()).orElseThrow(() -> new ApiException(ErrorCode.VEHICLE_NOT_FOUND));
        if (details.serviceRecordId() != null) {
            records.findAndLock(details.serviceRecordId())
                    .filter(work -> work.getVehicleId().equals(details.vehicleId()))
                    .orElseThrow(() -> new ApiException(ErrorCode.SERVICE_RECORD_NOT_FOUND));
        }
        requireRoom(details.sizeBytes());
        attachments.saveAndFlush(new Attachment(file.id(), details, me.userId(), clock.instant()));
        files.keep(file);
        auditLog.recordChange(me.userId(), AuditAction.CREATED, AuditSubject.ATTACHMENT, file.id(), null, details);
        return file.id();
    }

    /** What a request with this key has already stored. Nobody has to look for viruses in it again. */
    @Transactional(readOnly = true)
    Optional<AttachmentResponse> findStored(UUID requestKey) {
        return requestKeys.find(requestKey, KeyedOperation.UPLOAD_ATTACHMENT).map(this::get);
    }

    private AttachmentResponse get(UUID id) {
        return attachments
                .findItem(id)
                .map(this::withAddress)
                .orElseThrow(() -> new ApiException(ErrorCode.ATTACHMENT_NOT_FOUND));
    }

    /** Locks the vehicle first, as an erasure does, or each could wait for the other. */
    @Transactional
    void delete(SignedInUser me, UUID id) {
        attachments
                .findVehicleId(id)
                .flatMap(vehicles::findAndLock)
                .orElseThrow(() -> new ApiException(ErrorCode.ATTACHMENT_NOT_FOUND));
        Attachment attachment =
                attachments.findAndLock(id).orElseThrow(() -> new ApiException(ErrorCode.ATTACHMENT_NOT_FOUND));
        if (me.role() != Role.OWNER && !attachment.getUploadedBy().equals(me.userId())) {
            throw new ApiException(ErrorCode.FORBIDDEN);
        }
        auditLog.recordChange(
                me.userId(), AuditAction.DELETED, AuditSubject.ATTACHMENT, id, attachment.details(), null);
        files.deleteLater(List.of(attachment.discarded()));
        attachments.delete(attachment);
    }

    /** Part of the transaction that deletes the vehicle, which it has already locked. */
    @EventListener
    void deleteAllOf(VehicleDeleted event) {
        files.deleteAllOfVehicleLater(event.shopId(), event.vehicleId());
    }

    /** Part of the transaction that deletes the work, which it has already locked. */
    @EventListener
    void deleteAllOf(ServiceRecordDeleted event) {
        files.deleteAllOfRecordLater(event.shopId(), event.serviceRecordId());
    }

    private void requireRoom(int sizeBytes) {
        if (attachments.sumSizeBytes() + sizeBytes > settings.perShop().toBytes()) {
            throw new ApiException(ErrorCode.STORAGE_FULL);
        }
    }

    /** Without a storage nobody could open the files, and a list that hides them would look as if they were gone. */
    private AttachmentResponse withAddress(AttachmentItem item) {
        String address = files.addressOf(FileStorage.keyOf(item.shopId(), item.id()))
                .orElseThrow(() -> new ApiException(ErrorCode.UPLOADS_UNAVAILABLE));
        return item.at(address);
    }
}
