package com.carservice.message;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.common.paging.PageResponse;
import com.carservice.customer.CustomerConsents;
import com.carservice.customer.CustomerRepository;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopDetails;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.SignedInUser;
import com.carservice.vehicle.VehicleRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** The log of what customers were told, and what people change in it: that somebody has called, or wants to hear no more. */
@Service
public class CustomerMessageService {

    private static final int MONTHS_KEPT = 24;

    private final CustomerMessageRepository messages;
    private final DueVehicles dueVehicles;
    private final VehicleRepository vehicles;
    private final CustomerRepository customers;
    private final CustomerConsents consents;
    private final ShopRepository shops;
    private final Clock clock;

    CustomerMessageService(
            CustomerMessageRepository messages,
            DueVehicles dueVehicles,
            VehicleRepository vehicles,
            CustomerRepository customers,
            CustomerConsents consents,
            ShopRepository shops,
            Clock clock) {
        this.messages = messages;
        this.dueVehicles = dueVehicles;
        this.vehicles = vehicles;
        this.customers = customers;
        this.consents = consents;
        this.shops = shops;
        this.clock = clock;
    }

    /**
     * Newest first. With one view of the database, or a message could go between the search and its row.
     *
     * @param customerId and the other filters null to leave nothing out
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    PageResponse<CustomerMessageResponse> list(
            @Nullable UUID customerId, @Nullable UUID appointmentId, @Nullable MessageStatus status, Pageable page) {
        Page<UUID> found = messages.findIds(customerId, appointmentId, status, page);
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
     * its customer the same and makes two calls at once take turns, so the second one finds it noted.
     */
    @Transactional
    void noteCall(SignedInUser me, UUID vehicleId) {
        vehicles.findAndLock(vehicleId).orElseThrow(() -> new ApiException(ErrorCode.VEHICLE_NOT_FOUND));
        Shop shop = shops.findById(me.shopId()).orElseThrow();
        Instant now = clock.instant();
        List<DueItem> toldAbout = dueVehicles.findOf(shop, vehicleId);
        for (DueItem item : toldAbout) {
            Topic topic = item.topic();
            String occasion = topic.occasionOfCall();
            if (!messages.exists(topic.customerId(), vehicleId, topic.kind(), topic.subjectId(), occasion)) {
                messages.save(CustomerMessage.called(
                        PlannedMessage.about(topic, occasion, item.dueOn(), now, now), me.userId(), now));
            }
        }
        List<Topic> topics = toldAbout.stream().map(DueItem::topic).toList();
        messages.findAndLockWaitingOf(vehicleId).stream()
                .filter(message -> !message.getKind().isAboutAppointment() && topics.contains(message.topic()))
                .forEach(message -> message.skip(MessageReason.CHANGED));
    }

    /** What the page behind a link shows. Nothing about the customer: a message can reach the wrong phone. */
    @Transactional(readOnly = true)
    MessageLinkResponse describe(LinkOwner owner) {
        ShopDetails shop = shops.findById(owner.shopId()).orElseThrow().details();
        boolean stopped = customers
                .findById(owner.customerId())
                .map(customer -> !customer.agreesToAnything())
                .orElseThrow(CustomerMessageService::linkNotValid);
        return new MessageLinkResponse(shop.name(), shop.phone(), shop.language(), stopped);
    }

    @Transactional
    void stopAll(LinkOwner owner) {
        if (!consents.takeBackAll(owner.customerId())) {
            throw linkNotValid();
        }
        messages.skipWaitingOf(owner.customerId(), MessageReason.STOPPED);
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
