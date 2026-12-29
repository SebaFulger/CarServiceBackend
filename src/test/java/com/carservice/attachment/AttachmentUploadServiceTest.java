package com.carservice.attachment;

import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.web.SentFile;
import com.carservice.storage.FileStorage;
import com.carservice.storage.FileType;
import com.carservice.storage.StoredFile;
import com.carservice.support.SentFiles;
import com.carservice.support.TestFiles;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AttachmentUploadServiceTest {

    private static final UUID CAR = UUID.randomUUID();
    private static final SignedInUser ME =
            new SignedInUser(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), Role.MECHANIC);
    private static final NewAttachment WANTED = new NewAttachment(CAR, null, AttachmentKind.AFTER, "gata.pdf");
    private static final StoredFile STORED = new StoredFile(UUID.randomUUID(), "shop/file", Instant.EPOCH);

    private final FileStorage files = mock();
    private final AttachmentService attachments = mock();
    private final AttachmentUploadService service = new AttachmentUploadService(files, attachments);

    /** The type in the row is the one that was checked. */
    @Test
    void storesAFileOnlyOnceThereIsAPlaceForIt() {
        SentFile photo = SentFiles.of("image/jpeg", TestFiles.jpeg());
        when(files.store(ME.shopId(), photo, FileType.JPEG)).thenReturn(STORED);

        service.upload(ME, WANTED, photo);

        var order = inOrder(files, attachments);
        order.verify(files).requireOpen();
        order.verify(attachments).requirePlaceFor(WANTED, photo.size());
        order.verify(files).store(ME.shopId(), photo, FileType.JPEG);
        order.verify(attachments)
                .add(
                        ME,
                        new AttachmentDetails(CAR, null, AttachmentKind.AFTER, "gata.pdf", "image/jpeg", photo.size()),
                        STORED);
    }

    @Test
    void storesNothingThatHasNoPlaceOrIsNotWhatItIsCalled() {
        SentFile page = SentFiles.of("image/jpeg", TestFiles.text("<script>"));
        assertRefused(ErrorCode.FILE_NOT_ACCEPTED, page);

        doThrow(new ApiException(ErrorCode.VEHICLE_NOT_FOUND)).when(attachments).requirePlaceFor(any(), anyInt());
        assertRefused(ErrorCode.VEHICLE_NOT_FOUND, SentFiles.of("image/jpeg", TestFiles.jpeg()));

        verify(files, never()).store(any(), any(), any());
        verify(attachments, never()).add(any(), any(), any());
    }

    @Test
    void asksNobodyWhileUploadsAreOff() {
        doThrow(new ApiException(ErrorCode.UPLOADS_UNAVAILABLE)).when(files).requireOpen();

        assertRefused(ErrorCode.UPLOADS_UNAVAILABLE, SentFiles.of("image/jpeg", new byte[0]));

        verifyNoInteractions(attachments);
    }

    private void assertRefused(ErrorCode code, SentFile file) {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.upload(ME, WANTED, file))
                .extracting(ApiException::code)
                .isEqualTo(code);
    }
}
