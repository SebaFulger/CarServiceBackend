package com.carservice.attachment;

import com.carservice.common.openapi.Refuses;
import com.carservice.common.paging.PageResponse;
import com.carservice.common.paging.Paging;
import com.carservice.common.web.SentFile;
import com.carservice.requestkey.RequestKeys;
import com.carservice.tenancy.SignedInUser;
import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1", produces = MediaType.APPLICATION_JSON_VALUE)
class AttachmentController {

    private final AttachmentUploadService uploads;
    private final AttachmentService attachments;

    AttachmentController(AttachmentUploadService uploads, AttachmentService attachments) {
        this.uploads = uploads;
        this.attachments = attachments;
    }

    /** The body is the file itself. Only under /uploads/ may it be larger than other bodies. */
    @RolesAllowed({"OWNER", "MECHANIC"})
    @PostMapping(
            path = "/uploads/attachments",
            consumes = {MediaType.IMAGE_JPEG_VALUE, MediaType.IMAGE_PNG_VALUE, MediaType.APPLICATION_PDF_VALUE})
    @ResponseStatus(HttpStatus.CREATED)
    @Refuses({404, 409, 503})
    AttachmentResponse uploadAttachment(
            @AuthenticationPrincipal SignedInUser me,
            @RequestParam UUID vehicleId,
            @RequestParam(required = false) UUID serviceRecordId,
            @RequestParam(defaultValue = "OTHER") AttachmentKind kind,
            @RequestParam @Size(min = 1, max = 200) String fileName,
            @RequestHeader(name = RequestKeys.HEADER, required = false) UUID idempotencyKey,
            @RequestAttribute SentFile sentFile) {
        return uploads.upload(
                me, idempotencyKey, new NewAttachment(vehicleId, serviceRecordId, kind, fileName), sentFile);
    }

    @RolesAllowed({"OWNER", "MECHANIC", "READ_ONLY"})
    @GetMapping("/attachments")
    PageResponse<AttachmentResponse> listAttachments(
            @RequestParam UUID vehicleId,
            @RequestParam(required = false) UUID serviceRecordId,
            @RequestParam(defaultValue = "0") @Min(0) @Max(Paging.LAST_PAGE) Integer page,
            @RequestParam(defaultValue = Paging.DEFAULT_SIZE) @Min(1) @Max(Paging.MAX_SIZE) Integer size) {
        return attachments.list(vehicleId, serviceRecordId, PageRequest.of(page, size));
    }

    @RolesAllowed({"OWNER", "MECHANIC"})
    @DeleteMapping("/attachments/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Refuses(404)
    void deleteAttachment(@AuthenticationPrincipal SignedInUser me, @PathVariable UUID id) {
        attachments.delete(me, id);
    }
}
