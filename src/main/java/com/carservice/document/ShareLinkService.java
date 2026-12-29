package com.carservice.document;

import com.carservice.audit.AuditAction;
import com.carservice.audit.AuditLog;
import com.carservice.audit.AuditSubject;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.paging.PageResponse;
import com.carservice.mail.SiteProperties;
import com.carservice.servicerecord.ServiceRecordDeleted;
import com.carservice.servicerecord.ServiceRecordRepository;
import com.carservice.tenancy.ShopToken;
import com.carservice.tenancy.SignedInUser;
import com.carservice.vehicle.VehicleDeleted;
import com.carservice.vehicle.VehicleRepository;
import com.carservice.vehicle.VehicleTransferred;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Makes and ends share links. The vehicle is locked as whoever deletes it or gives it away does, so none outlives that. */
@Service
public class ShareLinkService {

    /** A page of the web app. Browsers do not send what comes after the #. */
    private static final String PAGE = "/s#";

    private final ShareLinkRepository links;
    private final VehicleRepository vehicles;
    private final ServiceRecordRepository records;
    private final SiteProperties site;
    private final AuditLog auditLog;
    private final Clock clock;

    ShareLinkService(
            ShareLinkRepository links,
            VehicleRepository vehicles,
            ServiceRecordRepository records,
            SiteProperties site,
            AuditLog auditLog,
            Clock clock) {
        this.links = links;
        this.vehicles = vehicles;
        this.records = records;
        this.site = site;
        this.auditLog = auditLog;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    PageResponse<ShareLinkResponse> list(UUID vehicleId, Pageable page) {
        return PageResponse.from(
                links.findWorkingOfVehicle(vehicleId, clock.instant(), page).map(ShareLinkResponse::from));
    }

    @Transactional
    NewShareLinkResponse create(SignedInUser me, CreateShareLinkRequest request) {
        vehicles.findAndLock(request.vehicleId()).orElseThrow(() -> new ApiException(ErrorCode.VEHICLE_NOT_FOUND));
        if (request.serviceRecordId() != null) {
            records.findAndLock(request.serviceRecordId())
                    .filter(work -> work.getVehicleId().equals(request.vehicleId()))
                    .orElseThrow(() -> new ApiException(ErrorCode.SERVICE_RECORD_NOT_FOUND));
        }
        Instant now = clock.instant();
        var details =
                new ShareLinkDetails(request.vehicleId(), request.serviceRecordId(), now.plus(request.lifetime()));
        ShopToken token = ShopToken.generate(me.shopId());
        ShareLink link = links.saveAndFlush(new ShareLink(details, token.hash(), me.userId(), now));
        auditLog.recordChange(me.userId(), AuditAction.CREATED, AuditSubject.SHARE_LINK, link.getId(), null, details);
        return new NewShareLinkResponse(ShareLinkResponse.from(link), site.url() + PAGE + token.text());
    }

    @Transactional
    void delete(SignedInUser me, UUID id) {
        ShareLink link = links.findAndLock(id).orElseThrow(() -> new ApiException(ErrorCode.SHARE_LINK_NOT_FOUND));
        logDeletion(me, link);
        links.deleteById(id);
    }

    /** In every shop, if the caller has opened the system scope. */
    @Transactional
    public int deleteExpired() {
        return links.deleteExpired(clock.instant());
    }

    /** Whoever had the car before must not see what is done to it from now on. */
    @EventListener
    void deleteAllOf(VehicleTransferred event) {
        links.findAndLockAllOfVehicle(event.vehicleId()).forEach(link -> logDeletion(event.by(), link));
        links.deleteAllOfVehicle(event.vehicleId());
    }

    @EventListener
    void deleteAllOf(VehicleDeleted event) {
        links.deleteAllOfVehicle(event.vehicleId());
    }

    @EventListener
    void deleteAllOf(ServiceRecordDeleted event) {
        links.deleteAllOfRecord(event.serviceRecordId());
    }

    private void logDeletion(SignedInUser me, ShareLink link) {
        auditLog.recordChange(
                me.userId(), AuditAction.DELETED, AuditSubject.SHARE_LINK, link.getId(), link.details(), null);
    }
}
