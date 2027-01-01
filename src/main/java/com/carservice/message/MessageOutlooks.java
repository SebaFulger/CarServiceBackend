package com.carservice.message;

import com.carservice.appointment.MessageBarrier;
import com.carservice.appointment.NoticeKind;
import com.carservice.appointment.ShopSettings;
import com.carservice.appointment.ShopSettingsRepository;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.customer.Customer;
import com.carservice.customer.CustomerConsents;
import com.carservice.customer.CustomerRepository;
import com.carservice.message.VehicleOutlookResponse.Item;
import com.carservice.message.VehicleOutlookResponse.NextReminder;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.SignedInUser;
import com.carservice.vehicle.Vehicle;
import com.carservice.vehicle.VehicleRepository;
import com.carservice.vehicle.VehicleSummary;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Says whether messages reach a customer, and what the one of a vehicle has heard and will hear of what it needs. */
@Service
class MessageOutlooks {

    /** Also what ran out long ago, because its customer may have been told. */
    private static final LocalDate EVER = LocalDate.of(1900, 1, 1);

    private static final LocalDate ALWAYS = LocalDate.of(9999, 12, 31);

    private final DueItems items;
    private final PastMessages pastMessages;
    private final VehicleRepository vehicles;
    private final CustomerRepository customers;
    private final CustomerConsents consents;
    private final ShopSettingsRepository settings;
    private final ShopRepository shops;
    private final Channels channels;
    private final WhatToTell whatToTell;
    private final MessageLimits limits;
    private final MessageWriter writer;
    private final Clock clock;

    MessageOutlooks(
            DueItems items,
            PastMessages pastMessages,
            VehicleRepository vehicles,
            CustomerRepository customers,
            CustomerConsents consents,
            ShopSettingsRepository settings,
            ShopRepository shops,
            Channels channels,
            WhatToTell whatToTell,
            MessageLimits limits,
            MessageWriter writer,
            Clock clock) {
        this.items = items;
        this.pastMessages = pastMessages;
        this.vehicles = vehicles;
        this.customers = customers;
        this.consents = consents;
        this.settings = settings;
        this.shops = shops;
        this.channels = channels;
        this.whatToTell = whatToTell;
        this.limits = limits;
        this.writer = writer;
        this.clock = clock;
    }

    /** Without the limits, which are about one message and not about the customer. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    CustomerReachResponse ofCustomer(SignedInUser me, UUID customerId) {
        Customer customer =
                customers.findById(customerId).orElseThrow(() -> new ApiException(ErrorCode.CUSTOMER_NOT_FOUND));
        Shop shop = shops.findById(me.shopId()).orElseThrow();
        Way way = wayTo(
                customer, channels.reachOf(customer), null, settings.find().orElse(null), shop);
        return new CustomerReachResponse(
                way.isOpen() ? way.channel() : null,
                way.barrier(),
                consents.findStopOfOthers(customer).orElse(null));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    VehicleOutlookResponse ofVehicle(SignedInUser me, UUID vehicleId, SmsRoom smsOfAll) {
        Vehicle vehicle = vehicles.findById(vehicleId).orElseThrow(() -> new ApiException(ErrorCode.VEHICLE_NOT_FOUND));
        // Without a customer, or with one who is archived, nothing is found.
        List<DueItem> needs = Arrays.stream(NoticeKind.values())
                .flatMap(kind -> items.findOf(vehicleId, kind, EVER, ALWAYS).stream())
                .toList();
        if (needs.isEmpty()) {
            return new VehicleOutlookResponse(List.of());
        }
        Shop shop = shops.findById(me.shopId()).orElseThrow();
        ShopSettings chosen = settings.find().orElse(null);
        Customer customer = customers.findById(vehicle.getCustomerId()).orElseThrow();
        Reach reach = channels.reachOf(customer);
        TellingHistory history = pastMessages.before(needs, null);
        return new VehicleOutlookResponse(needs.stream()
                .map(need -> {
                    Way way = wayTo(customer, reach, need.kind(), chosen, shop);
                    return new Item(
                            need.kind(),
                            need.jobTemplate() == null
                                    ? null
                                    : need.jobTemplate().id(),
                            history.lastTold(need.topic()).orElse(null),
                            way.isOpen()
                                    ? nextOf(need, history, reach, vehicle, shop, smsOfAll)
                                            .orElse(null)
                                    : null);
                })
                .filter(item -> item.told() != null || item.next() != null)
                .toList());
    }

    /** Empty too if there is no room for it by SMS. Whoever sends would drop it then, and somebody has to call. */
    private Optional<NextReminder> nextOf(
            DueItem need, TellingHistory history, Reach reach, Vehicle vehicle, Shop shop, SmsRoom smsOfAll) {
        return whatToTell.nextReminderOf(need, history, shop, clock.instant()).flatMap(next -> {
            Supplier<Sms> sms = () -> asSms(need, reach, vehicle, next.dueAt(), shop);
            Way way = reach.choose(false, () -> limits.haveRoomFor(sms.get(), shop, smsOfAll, next.dueAt()));
            Optional<Instant> leaves = way.isOpen()
                    ? Optional.of(next.dueAt())
                    : limits.waitsUntil(sms.get(), shop, smsOfAll, next.kind(), next.dueAt())
                            .filter(later -> later.isBefore(next.expiresAt()));
            return leaves.map(at -> new NextReminder(LocalDate.ofInstant(at, shop.getTimeZone()), way.channel()));
        });
    }

    private Sms asSms(DueItem need, Reach reach, Vehicle vehicle, Instant at, Shop shop) {
        String licensePlate = VehicleSummary.from(vehicle).licensePlate();
        LocalDate day = LocalDate.ofInstant(at, shop.getTimeZone());
        Sentence sentence = writer.remindOf(need, licensePlate, vehicle.getMileageKm(), day, shop);
        return writer.asSms(sentence, reach.mobile(), writer.linkWith(LinkToken.next()), shop);
    }

    /** @param kind null for any of them */
    private static Way wayTo(
            Customer customer, Reach reach, @Nullable NoticeKind kind, @Nullable ShopSettings chosen, Shop shop) {
        Way way = reach.choose(false, () -> true);
        MessageBarrier barrier = Barriers.find(shop, chosen, customer, kind);
        return barrier == null ? way : new Way(way.channel(), barrier);
    }
}
