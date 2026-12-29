package com.carservice.attachment;

import com.carservice.common.web.SentFile;
import com.carservice.storage.FileStorage;
import com.carservice.storage.FileType;
import com.carservice.storage.StoredFile;
import com.carservice.tenancy.SignedInUser;
import org.springframework.stereotype.Service;

/**
 * Takes a file in. The scanner and the storage may be slow, so they are asked between two transactions, and everything
 * that could have changed meanwhile is checked in both.
 */
@Service
class AttachmentUploadService {

    private final FileStorage files;
    private final AttachmentService attachments;

    AttachmentUploadService(FileStorage files, AttachmentService attachments) {
        this.files = files;
        this.attachments = attachments;
    }

    AttachmentResponse upload(SignedInUser me, NewAttachment wanted, SentFile file) {
        files.requireOpen();
        attachments.requirePlaceFor(wanted, file.size());
        FileType type = FileType.of(file);
        StoredFile stored = files.store(me.shopId(), file, type);
        var details = new AttachmentDetails(
                wanted.vehicleId(),
                wanted.serviceRecordId(),
                wanted.kind(),
                wanted.fileName(),
                type.contentType(),
                file.size());
        return attachments.add(me, details, stored);
    }
}
