package com.carservice.attachment;

import com.carservice.storage.DiscardedFile;
import com.carservice.storage.FileStorage;
import com.carservice.tenancy.TenantOwnedEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/** A file of a vehicle, or of work on it. The row goes at once when it is deleted, and the file itself later. */
@Entity
@Immutable
@Table(name = "attachments")
class Attachment extends TenantOwnedEntity {

    private UUID vehicleId;
    private UUID serviceRecordId;

    @Enumerated(EnumType.STRING)
    private AttachmentKind kind;

    private String fileName;
    private String contentType;
    private int sizeBytes;
    private UUID uploadedBy;
    private Instant createdAt;

    protected Attachment() {}

    /** @param id of the stored file, whose key is made of it */
    Attachment(UUID id, AttachmentDetails details, UUID uploadedBy, Instant createdAt) {
        super(id);
        this.vehicleId = details.vehicleId();
        this.serviceRecordId = details.serviceRecordId();
        this.kind = details.kind();
        this.fileName = details.fileName();
        this.contentType = details.contentType();
        this.sizeBytes = details.sizeBytes();
        this.uploadedBy = uploadedBy;
        this.createdAt = createdAt;
    }

    AttachmentDetails details() {
        return new AttachmentDetails(vehicleId, serviceRecordId, kind, fileName, contentType, sizeBytes);
    }

    UUID getUploadedBy() {
        return uploadedBy;
    }

    DiscardedFile discarded() {
        return new DiscardedFile(FileStorage.keyOf(getShopId(), getId()), getShopId(), vehicleId, sizeBytes);
    }
}
