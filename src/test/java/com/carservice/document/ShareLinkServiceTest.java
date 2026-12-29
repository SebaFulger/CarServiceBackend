package com.carservice.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.mail.SiteProperties;
import com.carservice.servicerecord.ServiceRecord;
import com.carservice.servicerecord.ServiceRecordDeleted;
import com.carservice.servicerecord.ServiceRecordRepository;
import com.carservice.tenancy.Role;
import com.carservice.tenancy.ShopToken;
import com.carservice.tenancy.SignedInUser;
import com.carservice.vehicle.Vehicle;
import com.carservice.vehicle.VehicleDeleted;
import com.carservice.vehicle.VehicleRepository;
import com.carservice.vehicle.VehicleTransferred;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

class ShareLinkServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-29T12:00:00Z");
    private static final SignedInUser ME =
            new SignedInUser(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), Role.MECHANIC);
    private static final UUID CAR = UUID.randomUUID();
    private static final UUID WORK = UUID.randomUUID();
    private static final String PAGE = "https://carservice.test/s#";

    private final ShareLinkRepository links = mock();
    private final VehicleRepository vehicles = mock();
    private final ServiceRecordRepository records = mock();
    private final AuditLog auditLog = mock();
    private final ShareLinkService service = new ShareLinkService(
            links,
            vehicles,
            records,
            new SiteProperties("https://carservice.test"),
            auditLog,
            Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void storeACarWithWork() {
        when(vehicles.findAndLock(CAR)).thenReturn(Optional.of(mock(Vehicle.class)));
        storeWork(WORK, CAR);
        when(links.saveAndFlush(any())).then(returnsFirstArg());
    }

    @Test
    void showsTheTokenOnceAndKeepsOnlyItsHash() {
        String url =
                service.create(ME, new CreateShareLinkRequest(CAR, null, null)).url();

        assertThat(url).startsWith(PAGE);
        ShopToken token = ShopToken.parse(url.substring(PAGE.length())).orElseThrow();
        assertThat(token.shopId()).isEqualTo(ME.shopId());
        verify(links)
                .saveAndFlush(
                        argThat(saved -> saved.getTokenHash().equals(token.hash()) && saved.getCreatedAt() == NOW));
    }

    @Test
    void worksForThirtyDaysUnlessSomeoneWantsOtherwise() {
        var thirtyDays = new ShareLinkDetails(CAR, null, Instant.parse("2027-01-28T12:00:00Z"));
        var oneDay = new ShareLinkDetails(CAR, WORK, Instant.parse("2026-12-30T12:00:00Z"));

        service.create(ME, new CreateShareLinkRequest(CAR, null, null));
        service.create(ME, new CreateShareLinkRequest(CAR, WORK, 1));

        for (ShareLinkDetails details : List.of(thirtyDays, oneDay)) {
            verify(auditLog)
                    .recordChange(
                            eq(ME.userId()),
                            eq(AuditAction.CREATED),
                            eq(AuditSubject.SHARE_LINK),
                            any(),
                            isNull(),
                            eq(details));
        }
    }

    @Test
    void sharesNothingThatIsNotThere() {
        UUID elsewhere = UUID.randomUUID();
        storeWork(elsewhere, UUID.randomUUID());

        assertRefused(ErrorCode.VEHICLE_NOT_FOUND, () -> create(UUID.randomUUID(), null));
        assertRefused(ErrorCode.SERVICE_RECORD_NOT_FOUND, () -> create(CAR, UUID.randomUUID()));
        assertRefused(ErrorCode.SERVICE_RECORD_NOT_FOUND, () -> create(CAR, elsewhere));
        verify(links, never()).saveAndFlush(any());
        verifyNoInteractions(auditLog);
    }

    @Test
    void stopsALinkAndLogsWho() {
        UUID id = UUID.randomUUID();
        ShareLink link = link();
        when(links.findAndLock(id)).thenReturn(Optional.of(link));

        service.delete(ME, id);

        verify(links).deleteById(id);
        verifyLoggedDeletion(link);
        assertRefused(ErrorCode.SHARE_LINK_NOT_FOUND, () -> service.delete(ME, UUID.randomUUID()));
    }

    @Test
    void stopsAllLinksOfACarThatGetsAnotherOwner() {
        ShareLink link = link();
        when(links.findAndLockAllOfVehicle(CAR)).thenReturn(List.of(link));

        service.deleteAllOf(new VehicleTransferred(ME, CAR));

        verify(links).deleteAllOfVehicle(CAR);
        verifyLoggedDeletion(link);
    }

    @Test
    void deletesLinksWithWhatTheyShow() {
        service.deleteAllOf(new VehicleDeleted(CAR));
        service.deleteAllOf(new ServiceRecordDeleted(WORK));

        verify(links).deleteAllOfVehicle(CAR);
        verify(links).deleteAllOfRecord(WORK);
    }

    private void create(UUID vehicle, UUID work) {
        service.create(ME, new CreateShareLinkRequest(vehicle, work, null));
    }

    private void storeWork(UUID id, UUID car) {
        ServiceRecord work = mock();
        when(work.getVehicleId()).thenReturn(car);
        when(records.findAndLock(id)).thenReturn(Optional.of(work));
    }

    private static ShareLink link() {
        return new ShareLink(new ShareLinkDetails(CAR, WORK, NOW), "hash", ME.userId(), NOW);
    }

    private void verifyLoggedDeletion(ShareLink link) {
        verify(auditLog)
                .recordChange(
                        ME.userId(), AuditAction.DELETED, AuditSubject.SHARE_LINK, link.getId(), link.details(), null);
    }

    private static void assertRefused(ErrorCode code, Executable call) {
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(call::execute)
                .extracting(ApiException::code)
                .isEqualTo(code);
    }
}
