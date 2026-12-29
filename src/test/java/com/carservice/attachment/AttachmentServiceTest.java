package com.carservice.attachment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.servicerecord.ServiceRecord;
import com.carservice.servicerecord.ServiceRecordDeleted;
import com.carservice.servicerecord.ServiceRecordRepository;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import com.carservice.storage.DiscardedFile;
import com.carservice.storage.FileStorage;
import com.carservice.storage.StoredFile;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.SignedInUser;
import com.carservice.vehicle.Vehicle;
import com.carservice.vehicle.VehicleDeleted;
import com.carservice.vehicle.VehicleRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.util.unit.DataSize;

class AttachmentServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-29T12:00:00Z");
    private static final UUID SHOP = UUID.randomUUID();
    private static final UUID CAR = UUID.randomUUID();
    private static final UUID WORK = UUID.randomUUID();
    private static final UUID WORK_ON_ANOTHER_CAR = UUID.randomUUID();
    private static final UUID FILE = UUID.randomUUID();
    private static final SignedInUser OWNER = signedIn(Role.OWNER);
    private static final SignedInUser MECHANIC = signedIn(Role.MECHANIC);
    private static final StoredFile STORED = new StoredFile(FILE, SHOP + "/" + FILE, NOW);
    private static final DiscardedFile DISCARDED = new DiscardedFile(SHOP + "/" + FILE, SHOP, CAR, 10);
    private static final int LIMIT = 1000;

    private final AttachmentRepository attachments = mock();
    private final VehicleRepository vehicles = mock();
    private final ServiceRecordRepository records = mock();
    private final ShopRepository shops = mock();
    private final FileStorage files = mock();
    private final AuditLog auditLog = mock();
    private final AttachmentService service = new AttachmentService(
            attachments,
            vehicles,
            records,
            shops,
            files,
            new AttachmentProperties(DataSize.ofBytes(LIMIT)),
            auditLog,
            Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void storeACarWithWork() {
        when(shops.findAndLock(SHOP)).thenReturn(Optional.of(mock(Shop.class)));
        when(vehicles.findById(CAR)).thenReturn(Optional.of(mock(Vehicle.class)));
        when(vehicles.findAndLock(CAR)).thenReturn(Optional.of(mock(Vehicle.class)));
        storeWork(WORK, CAR);
        storeWork(WORK_ON_ANOTHER_CAR, UUID.randomUUID());
        when(attachments.getItem(FILE)).thenReturn(item());
        when(files.addressOf(SHOP + "/" + FILE)).thenReturn(Optional.of("https://files.example/x"));
    }

    @Test
    void savesTheRowAndKeepsTheFileUnderTheLocksOfWhoeverCouldDeleteThem() {
        AttachmentResponse added = service.add(MECHANIC, details(WORK, 10), STORED);

        assertThat(added.url()).isEqualTo("https://files.example/x");
        var order = inOrder(shops, vehicles, records, attachments, files);
        order.verify(shops).findAndLock(SHOP);
        order.verify(vehicles).findAndLock(CAR);
        order.verify(records).findAndLock(WORK);
        order.verify(attachments).sumSizeBytes();
        order.verify(attachments).saveAndFlush(any());
        order.verify(files).keep(STORED);
        verify(auditLog)
                .recordChange(
                        MECHANIC.userId(), AuditAction.CREATED, AuditSubject.ATTACHMENT, FILE, null, details(WORK, 10));
    }

    @Test
    void logsNothingAboutAFileThatIsBeingDeleted() {
        doThrow(new ApiException(ErrorCode.UPLOADS_UNAVAILABLE)).when(files).keep(STORED);

        assertRefused(ErrorCode.UPLOADS_UNAVAILABLE, () -> service.add(OWNER, details(null, 10), STORED));

        verifyNoInteractions(auditLog);
    }

    /** Before the file is stored, and again after it, because anything can be deleted meanwhile. */
    @Test
    void refusesAFileForSomethingThatIsNotThere() {
        UUID unknown = UUID.randomUUID();
        for (UUID work : new UUID[] {unknown, WORK_ON_ANOTHER_CAR}) {
            assertRefused(ErrorCode.SERVICE_RECORD_NOT_FOUND, () -> service.requirePlaceFor(wanted(CAR, work), 10));
            assertRefused(ErrorCode.SERVICE_RECORD_NOT_FOUND, () -> service.add(OWNER, details(work, 10), STORED));
        }
        assertRefused(ErrorCode.VEHICLE_NOT_FOUND, () -> service.requirePlaceFor(wanted(unknown, null), 10));
        when(vehicles.findAndLock(CAR)).thenReturn(Optional.empty());
        assertRefused(ErrorCode.VEHICLE_NOT_FOUND, () -> service.add(OWNER, details(null, 10), STORED));

        verify(attachments, never()).saveAndFlush(any());
        service.requirePlaceFor(wanted(CAR, WORK), 10);
        service.requirePlaceFor(wanted(CAR, null), 10);
    }

    @Test
    void takesFilesUpToTheLimitOfTheShop() {
        when(attachments.sumSizeBytes()).thenReturn(LIMIT - 10L);

        service.requirePlaceFor(wanted(CAR, null), 10);
        service.add(OWNER, details(null, 10), STORED);
        assertRefused(ErrorCode.STORAGE_FULL, () -> service.requirePlaceFor(wanted(CAR, null), 11));
        assertRefused(ErrorCode.STORAGE_FULL, () -> service.add(OWNER, details(null, 11), STORED));
    }

    @Test
    void letsAMechanicDeleteOnlyWhatTheyHaveSent() {
        store(attachment(OWNER));
        assertRefused(ErrorCode.FORBIDDEN, () -> service.delete(MECHANIC, FILE));
        verify(files, never()).deleteLater(any());

        store(attachment(MECHANIC));
        service.delete(MECHANIC, FILE);
        service.delete(OWNER, FILE);
        assertRefused(ErrorCode.ATTACHMENT_NOT_FOUND, () -> service.delete(OWNER, UUID.randomUUID()));
    }

    @Test
    void deletesTheRowAndLeavesTheFileForLater() {
        Attachment file = attachment(MECHANIC);
        store(file);

        service.delete(OWNER, FILE);

        var order = inOrder(vehicles, attachments);
        order.verify(vehicles).findAndLock(CAR);
        order.verify(attachments).findAndLock(FILE);
        order.verify(attachments).deleteAll(List.of(file));
        verify(files).deleteLater(List.of(DISCARDED));
        verify(auditLog)
                .recordChange(
                        OWNER.userId(), AuditAction.DELETED, AuditSubject.ATTACHMENT, FILE, details(WORK, 10), null);
    }

    @Test
    void deletesTheFilesOfADeletedVehicleOrJob() {
        Attachment file = attachment(OWNER);
        when(attachments.findAndLockAllOfVehicle(CAR)).thenReturn(List.of(file));
        when(attachments.findAndLockAllOfRecord(WORK)).thenReturn(List.of(file));

        service.deleteAllOf(new VehicleDeleted(CAR));
        verify(files).deleteLater(List.of(DISCARDED));
        service.deleteAllOf(new ServiceRecordDeleted(WORK));

        verify(attachments, times(2)).deleteAll(List.of(file));
    }

    @Test
    void doesNothingForAVehicleWithoutFiles() {
        service.deleteAllOf(new VehicleDeleted(CAR));

        verifyNoInteractions(files);
        verify(attachments, never()).deleteAll(any());
    }

    /** Hiding the files would look as if they were lost. */
    @Test
    void saysThatTheStorageIsMissingInsteadOfShowingFilesWithoutAnAddress() {
        var page = PageRequest.of(0, 20);
        when(attachments.findItems(CAR, null, page)).thenReturn(new PageImpl<>(List.of(item())));
        assertThat(service.list(CAR, null, page).items()).hasSize(1);

        when(files.addressOf(anyString())).thenReturn(Optional.empty());
        assertRefused(ErrorCode.UPLOADS_UNAVAILABLE, () -> service.list(CAR, null, page));
    }

    private void storeWork(UUID id, UUID car) {
        ServiceRecord work = mock();
        when(work.getVehicleId()).thenReturn(car);
        when(records.findVehicleId(id)).thenReturn(Optional.of(car));
        when(records.findAndLock(id)).thenReturn(Optional.of(work));
    }

    private void store(Attachment attachment) {
        when(attachments.findVehicleId(FILE)).thenReturn(Optional.of(CAR));
        when(attachments.findAndLock(FILE)).thenReturn(Optional.of(attachment));
    }

    private static Attachment attachment(SignedInUser uploader) {
        var attachment = new Attachment(FILE, details(WORK, 10), uploader.userId(), NOW);
        ReflectionTestUtils.setField(attachment, "shopId", SHOP);
        return attachment;
    }

    private static NewAttachment wanted(UUID car, UUID work) {
        return new NewAttachment(car, work, AttachmentKind.OTHER, "fata.jpg");
    }

    private static AttachmentDetails details(UUID work, int sizeBytes) {
        return new AttachmentDetails(CAR, work, AttachmentKind.BEFORE, "fata.jpg", "image/jpeg", sizeBytes);
    }

    private static AttachmentItem item() {
        return new AttachmentItem(
                FILE,
                SHOP,
                CAR,
                WORK,
                AttachmentKind.BEFORE,
                "fata.jpg",
                "image/jpeg",
                10,
                OWNER.userId(),
                "Ștefan Moldovan",
                NOW);
    }

    private static SignedInUser signedIn(Role role) {
        return new SignedInUser(UUID.randomUUID(), SHOP, UUID.randomUUID(), role);
    }

    private static void assertRefused(ErrorCode code, Executable call) {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(call::execute)
                .extracting(ApiException::code)
                .isEqualTo(code);
    }
}
