package com.carservice.message;

import com.carservice.appointment.ShopSettingsRepository;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.paging.PageResponse;
import com.carservice.customer.CustomerConsents;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopDetails;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.SignedInUser;
import com.carservice.vehicle.VehicleRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** The log of what customers were told, and what people change in it: that somebody has called, or wants to hear no more. */
@Service
public class CustomerMessageService {

    private static final int MONTHS_KEPT = 24;
    private static final Duration DAY = Duration.ofDays(1);

    private final CustomerMessageRepository messages;
    private final DueVehicles dueVehicles;
    private final PastMessages pastMessages;
    private final VehicleRepository vehicles;
    private final ShopSettingsRepository settings;
    private final CustomerConsents consents;
    private final ShopRepository shops;
    private final MessageProperties limits;
    private final Clock clock;

    CustomerMessageService(
            CustomerMessageRepository messages,
            DueVehicles dueVehicles,
            PastMessages pastMessages,
            VehicleRepository vehicles,
            ShopSettingsRepository settings,
            CustomerConsents consents,
            ShopRepository shops,
            MessageProperties limits,
            Clock clock) {
        this.messages = messages;
        this.dueVehicles = dueVehicles;
        this.pastMessages = pastMessages;
        this.vehicles = vehicles;
        this.settings = settings;
        this.consents = consents;
        this.shops = shops;
        this.limits = limits;
        this.clock = clock;
    }

    /**
     * Newest first. With one view of the database, or a message could go between the search and its row.
     *
     * @param customerId and the other filters null to leave nothing out
     * @param vehicleId also finds what a former owner of it was told
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    PageResponse<CustomerMessageResponse> list(
            @Nullable UUID customerId,
            @Nullable UUID appointmentId,
            @Nullable UUID vehicleId,
            @Nullable MessageStatus status,
            Pageable page) {
        Page<UUID> found = messages.findIds(customerId, appointmentId, vehicleId, status, page);
        return PageResponse.from(new PageImpl<>(read(found.getContent()), page, found.getTotalElements()));
    }

    /** For an export of the customer, newest first. */
    @Transactional(readOnly = true)
    public List<UUID> findOfCustomer(UUID customerId, Limit limit) {
        return messages.findIdsOfCustomer(customerId, limit);
    }

    /** Newest first. Without those that are gone. */
    @Transactional(readOnly = true)
    public List<CustomerMessageResponse> read(Collection<UUID> ids) {
        return messages.findRows(ids).stream()
                .map(CustomerMessageResponse::from)
                .toList();
    }

    /**
     * Notes a call about everything that is due now, and drops the messages about it that wait. The lock on the vehicle keeps
     * its customer the same, so a second call finds it noted. The one on the settings comes first, as for whoever sends.
     *
     * @throws ApiException with RATE_LIMITED if the shop has noted too many in 24 hours
     */
    @Transactional
    void noteCall(SignedInUser me, UUID vehicleId) {
        settings.findAndLock();
        vehicles.findAndLock(vehicleId).orElseThrow(() -> new ApiException(ErrorCode.VEHICLE_NOT_FOUND));
        Shop shop = shops.findById(me.shopId()).orElseThrow();
        Instant now = clock.instant();
        List<DueItem> toldAbout = dueVehicles.findOf(shop, vehicleId);
        TellingHistory history = pastMessages.about(toldAbout);
        List<CustomerMessage> calls = toldAbout.stream()
                .filter(item -> !history.wasCalledAbout(item.topic()))
                .map(item -> CustomerMessage.called(
                        PlannedMessage.about(item.topic(), item.topic().occasionOfCall(), item.dueOn(), now, now),
                        me.userId(),
                        now))
                .toList();
        if (!calls.isEmpty()) {
            requireRoomForCalls(now);
            calls.forEach(messages::save);
        }
        List<Topic> topics = toldAbout.stream().map(DueItem::topic).toList();
        messages.findAndLockWaitingRemindersOf(vehicleId).stream()
                .filter(message -> topics.contains(message.topic()))
                .forEach(message -> message.skip(MessageReason.CHANGED));
    }

    /** Nobody speaks to that many people. Each call stays for two years on the disk that all shops share. */
    private void requireRoomForCalls(Instant now) {
        int most = limits.callsPerDay();
        messages.findCalls(now.minus(DAY), PageRequest.of(most - 1, 1)).stream()
                .findFirst()
                .ifPresent(noted -> {
                    throw ApiException.tryAgainAfter(ErrorCode.RATE_LIMITED, Duration.between(now, noted.plus(DAY)));
                });
    }

    /** What the page behind a link shows. Nothing about the customer: a message can reach the wrong phone. */
    @Transactional(readOnly = true)
    MessageLinkResponse describe(LinkOwner owner) {
        ShopDetails shop = shops.findById(owner.shopId()).orElseThrow().details();
        boolean stopped = consents.isTakenBack(owner.customerId(), owner.recipient())
                .orElseThrow(CustomerMessageService::linkNotValid);
        return new MessageLinkResponse(shop.name(), shop.phone(), shop.language(), stopped);
    }

    /**
     * For some of those who have the address. The lock on the settings comes first, as for whoever sends: that one can move many
     * messages at once.
     *
     * @return whether there may be more
     */
    @Transactional
    boolean stopSome(LinkOwner owner) {
        settings.findAndLock();
        List<UUID> stopped = consents.takeBackSome(owner.customerId(), owner.recipient())
                .orElseThrow(CustomerMessageService::linkNotValid);
        stopped.forEach(customer -> messages.skipWaitingOf(customer, MessageReason.STOPPED));
        return !stopped.isEmpty();
    }

    /** In every shop, if the caller has opened the system scope. With them the links in the messages end. */
    @Transactional
    public int deleteOld() {
        return messages.deleteOlderThan(
                clock.instant().atZone(ZoneOffset.UTC).minusMonths(MONTHS_KEPT).toInstant());
    }

    private static ApiException linkNotValid() {
        return new ApiException(ErrorCode.LINK_NOT_VALID);
    }
}
