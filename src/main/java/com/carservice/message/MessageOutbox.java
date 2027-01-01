package com.carservice.message;

import com.carservice.appointment.AnnouncedVisit;
import com.carservice.appointment.Announcements;
import com.carservice.appointment.AppointmentStatus;
import com.carservice.appointment.ShopSettings;
import com.carservice.appointment.ShopSettingsRepository;
import com.carservice.appointment.SmsCount;
import com.carservice.appointment.SmsUsage;
import com.carservice.common.Delivery;
import com.carservice.customer.ContactChannel;
import com.carservice.customer.Customer;
import com.carservice.customer.CustomerRepository;
import com.carservice.mail.SiteProperties;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import com.carservice.vehicle.Vehicle;
import com.carservice.vehicle.VehicleRepository;
import com.carservice.vehicle.VehicleSummary;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Hands out one message at a time, and notes what has become of it (ADR 0023). The provider is called in between, outside of
 * any transaction. Before that the message is noted as possibly sent, so that whatever happens to this process nobody sends
 * it again.
 *
 * <p>The order of locks is settings, appointment, message.
 */
@Service
class MessageOutbox {

    /** A page of the web app. Browsers do not send what comes after the #. */
    private static final String PAGE = "/m#";

    private static final Duration NEW_SHOP = Duration.ofDays(14);

    /** @param news what the customer learns about their appointment, or null for anything else */
    private record Content(
            Sentence sentence, LocalDate aboutOn, @Nullable AppointmentNews news) {}

    private final CustomerMessageRepository messages;
    private final DueItems items;
    private final PastMessages pastMessages;
    private final Announcements announcements;
    private final ShopSettingsRepository settings;
    private final ShopRepository shops;
    private final CustomerRepository customers;
    private final Channels channels;
    private final VehicleRepository vehicles;
    private final MessageWriter writer;
    private final WhatToTell whatToTell;
    private final SendingHours hours;
    private final MessageProperties limits;
    private final SmsCount smsCount;
    private final SiteProperties site;
    private final Clock clock;

    MessageOutbox(
            CustomerMessageRepository messages,
            DueItems items,
            PastMessages pastMessages,
            Announcements announcements,
            ShopSettingsRepository settings,
            ShopRepository shops,
            CustomerRepository customers,
            Channels channels,
            VehicleRepository vehicles,
            MessageWriter writer,
            WhatToTell whatToTell,
            SendingHours hours,
            MessageProperties limits,
            SmsCount smsCount,
            SiteProperties site,
            Clock clock) {
        this.messages = messages;
        this.items = items;
        this.pastMessages = pastMessages;
        this.announcements = announcements;
        this.settings = settings;
        this.shops = shops;
        this.customers = customers;
        this.channels = channels;
        this.vehicles = vehicles;
        this.writer = writer;
        this.whatToTell = whatToTell;
        this.hours = hours;
        this.limits = limits;
        this.smsCount = smsCount;
        this.site = site;
        this.clock = clock;
    }

    /**
     * Looks again whether everything still holds, and then takes the message. The caller has opened the scope of the shop.
     *
     * @param run what the database does not know
     * @return empty if somebody else has it, if it is not the time for it, or if it must not leave at all
     */
    @Transactional
    Optional<OutgoingMessage> take(UUID shopId, UUID id, SendingRun run) {
        // The messages of a shop take turns here, or two at once would each be the last one of the day, or of the
        // month.
        ShopSettings chosen = settings.findAndLock().orElse(null);
        AnnouncedVisit visit = messages.findAppointmentOf(id)
                .flatMap(announcements::findAndLock)
                .orElse(null);
        Instant now = clock.instant();
        CustomerMessage message = messages.findAndLockIfDue(id, now).orElse(null);
        if (message == null) {
            return Optional.empty();
        }
        Shop shop = shops.findById(shopId).orElseThrow();
        Instant allowed = hours.firstFrom(now, shop.getTimeZone(), message.getKind());
        if (message.isExpired(allowed)) {
            giveUp(message);
            return Optional.empty();
        }
        if (allowed.isAfter(now)) {
            message.waitUntil(allowed);
            return Optional.empty();
        }
        if (!shop.mayWriteToCustomers()) {
            message.skip(MessageReason.NOT_ALLOWED);
            return Optional.empty();
        }
        if (chosen != null && chosen.areMessagesHeld()) {
            // The planning has to note first what may have been sent before the restore.
            return Optional.empty();
        }
        if (chosen == null || !chosen.tellsAbout(message.getKind().setting())) {
            message.skip(MessageReason.CHANGED);
            return Optional.empty();
        }
        return take(message, visit, shop, now, run);
    }

    private Optional<OutgoingMessage> take(
            CustomerMessage message, @Nullable AnnouncedVisit visit, Shop shop, Instant now, SendingRun run) {
        Customer customer = customers.findById(message.getCustomerId()).orElseThrow();
        Reach reach = channels.reachOf(customer);
        if (!reach.agrees()) {
            message.skip(MessageReason.STOPPED);
            return Optional.empty();
        }
        Content content = customer.isArchived()
                ? null
                : contentOf(message, visit, shop, now).orElse(null);
        if (content == null) {
            message.skip(MessageReason.CHANGED);
            return Optional.empty();
        }
        String token = LinkToken.next();
        String link = site.url() + PAGE + token;
        Supplier<Sms> sms = () -> writer.asSms(content.sentence(), reach.mobile(), link, shop);
        Way way = reach.choose(message.wasHandedOver(), () -> hasRoomFor(sms.get(), shop, run));
        if (way.obstacle() == MessageReason.ADDRESS_REFUSED) {
            message.refuse(way.channel(), reach.typed(way.channel()));
            return Optional.empty();
        }
        MessageReason tooMany = findLimit(reach.addresses(), shop, now).orElse(null);
        if (tooMany != null) {
            skipOrWaitForTomorrow(message, tooMany, shop, now);
            return Optional.empty();
        }
        if (!way.isOpen()) {
            message.skip(way.obstacle());
            return Optional.empty();
        }
        Instant answersAgain = run.pausedUntil().getOrDefault(way.channel(), now);
        if (answersAgain.isAfter(now)) {
            // Later, and not only left where it is: a hundred of them would stand in front of all that go the other
            // way.
            message.expect(way.channel());
            message.waitUntil(answersAgain);
            return Optional.empty();
        }
        boolean bySms = way.channel() == ContactChannel.SMS;
        var outgoing = new OutgoingMessage(
                shop.getId(),
                message.getId(),
                bySms ? null : writer.asEmail(content.sentence(), reach.email(), link, shop),
                bySms ? sms.get() : null,
                announce(content.news(), visit));
        message.handOver(outgoing, LinkToken.hash(token), content.aboutOn(), now);
        return Optional.of(outgoing);
    }

    /** All of its parts, or none. */
    private boolean hasRoomFor(Sms sms, Shop shop, SendingRun run) {
        SmsUsage usage = smsCount.usageOf(shop.getId());
        return sms.parts() <= run.smsPartsLeft() && usage.used() + sms.parts() <= usage.limit();
    }

    /**
     * What the shop has no room for today may still help tomorrow. Then all that it has waiting goes there at once, or it would
     * take one after the other and hold up the others. Not an appointment: about that somebody has to call now. An address that
     * has had enough for a day gets no more of the same.
     */
    private void skipOrWaitForTomorrow(CustomerMessage message, MessageReason tooMany, Shop shop, Instant now) {
        if (tooMany != MessageReason.SHOP_LIMIT || message.getKind().isAboutAppointment()) {
            message.skip(tooMany);
            return;
        }
        ZoneId zone = shop.getTimeZone();
        Instant tomorrow =
                LocalDate.ofInstant(now, zone).plusDays(1).atStartOfDay(zone).toInstant();
        Instant next = hours.firstFrom(tomorrow, zone, message.getKind());
        messages.moveReminders(now, next);
        messages.skipReminders(now, next);
    }

    private OutgoingMessage.@Nullable Announced announce(
            @Nullable AppointmentNews news, @Nullable AnnouncedVisit visit) {
        if (news == null || visit == null) {
            return null;
        }
        announcements.note(visit.id(), news.countsOn());
        return new OutgoingMessage.Announced(visit.id(), visit.announcedStartsAt(), news.countsOn());
    }

    /** @return empty if there is nothing to say any more, because it has changed or somebody has said it */
    private Optional<Content> contentOf(
            CustomerMessage message, @Nullable AnnouncedVisit visit, Shop shop, Instant now) {
        Vehicle vehicle = vehicles.findById(message.getVehicleId()).orElse(null);
        if (vehicle == null) {
            return Optional.empty();
        }
        String licensePlate = VehicleSummary.from(vehicle).licensePlate();
        if (!message.getKind().isAboutAppointment()) {
            LocalDate today = LocalDate.ofInstant(now, shop.getTimeZone());
            return findDue(message, shop, today, now)
                    .map(item -> new Content(
                            writer.remindOf(item, licensePlate, vehicle.getMileageKm(), today, shop),
                            item.dueOn(),
                            null));
        }
        return Optional.ofNullable(visit)
                .filter(kept -> message.getCustomerId().equals(kept.customerId())
                        && message.getVehicleId().equals(kept.vehicleId()))
                .flatMap(kept -> message.getKind() == MessageKind.APPOINTMENT
                        ? AppointmentNews.of(kept, now)
                        : remindOf(kept, message, shop, now))
                .map(news -> new Content(
                        writer.tellOf(news.text(), news.startsAt(), licensePlate, shop),
                        LocalDate.ofInstant(news.startsAt(), shop.getTimeZone()),
                        news));
    }

    /** Asks what the planner has asked. So a vehicle that was sold, and a day that was changed, are not found any more. */
    private Optional<DueItem> findDue(CustomerMessage message, Shop shop, LocalDate today, Instant now) {
        MessageKind kind = message.getKind();
        List<DueItem> due = items.findOf(
                message.getVehicleId(),
                kind.setting(),
                ReminderWindow.from(kind, today),
                ReminderWindow.to(kind, today));
        TellingHistory history = pastMessages.before(due, message.getId());
        return due.stream()
                .filter(item -> item.topic().customerId().equals(message.getCustomerId())
                        && item.topic().subjectId().equals(message.getSubjectId())
                        && whatToTell
                                .remindOf(item, history, shop, now)
                                .filter(planned -> planned.occasion().equals(message.getOccasion()))
                                .isPresent())
                .findFirst();
    }

    private Optional<AppointmentNews> remindOf(AnnouncedVisit visit, CustomerMessage message, Shop shop, Instant now) {
        List<VisitMessage> others = messages.findAboutVisits(List.of(visit.id()), Instant.EPOCH).stream()
                .filter(other -> !other.id().equals(message.getId()))
                .toList();
        var coming = new ComingVisit(visit.id(), visit.vehicleId(), visit.customerId(), visit.startsAt());
        if (visit.status() != AppointmentStatus.CONFIRMED
                || whatToTell
                        .remindOf(coming, others, shop, now)
                        .filter(planned -> planned.occasion().equals(message.getOccasion()))
                        .isEmpty()) {
            return Optional.empty();
        }
        LocalDate today = LocalDate.ofInstant(now, shop.getTimeZone());
        boolean tomorrow =
                LocalDate.ofInstant(visit.startsAt(), shop.getTimeZone()).equals(today.plusDays(1));
        return Optional.of(new AppointmentNews(
                tomorrow ? MessageText.APPOINTMENT_TOMORROW : MessageText.APPOINTMENT_CONFIRMED,
                visit.startsAt(),
                visit.startsAt()));
    }

    /** Keeps the sender that all shops share from looking like spam. Beyond it the shop should call. */
    private Optional<MessageReason> findLimit(Collection<String> addresses, Shop shop, Instant now) {
        LocalDate today = LocalDate.ofInstant(now, shop.getTimeZone());
        Instant start = today.atStartOfDay(shop.getTimeZone()).toInstant();
        Instant planned = start.minus(ReminderWindow.LONGEST_WAIT);
        if (messages.countLeftTo(addresses, start, planned) >= limits.perCustomer()) {
            return Optional.of(MessageReason.CUSTOMER_LIMIT);
        }
        int most = shop.isYoungerThan(NEW_SHOP, now) ? limits.perNewShop() : limits.perShop();
        return messages.countLeft(start, planned) >= most ? Optional.of(MessageReason.SHOP_LIMIT) : Optional.empty();
    }

    /** Without an answer there is nothing to note: the row says already that nobody knows. */
    @Transactional
    void settle(OutgoingMessage sent, Delivery answer) {
        if (!answer.mayHaveLeft() && sent.announced() != null) {
            takeBack(sent.announced());
        }
        CustomerMessage message = messages.findAndLock(sent.id()).orElse(null);
        if (message == null) {
            return;
        }
        switch (answer) {
            case ACCEPTED -> message.accepted();
            case REFUSED_FOR_GOOD -> message.fail(MessageReason.ADDRESS_REFUSED);
            case REFUSED_FOR_NOW -> tryLater(message);
            case NO_ANSWER -> {}
        }
    }

    /** Something of ours went wrong before the message could be taken. Counted like a refusal, or it would block the rest. */
    @Transactional
    void postpone(UUID id) {
        messages.findAndLockIfDue(id, clock.instant()).ifPresent(message -> {
            message.countFailure();
            tryLater(message);
        });
    }

    private void tryLater(CustomerMessage message) {
        boolean replaced = message.getKind() == MessageKind.APPOINTMENT
                && message.getStatus() != MessageStatus.WAITING
                && !message.isErased()
                && messages.hasWaitingNotice(message.getSubjectId());
        if (message.isErased()) {
            message.fail(MessageReason.GAVE_UP);
        } else if (replaced) {
            // The appointment has changed meanwhile, and the newer notice says everything.
            message.skip(MessageReason.CHANGED);
        } else {
            Instant now = clock.instant();
            Shop shop = shops.findById(message.getShopId()).orElseThrow();
            message.tryAgainAt(hours.firstFrom(message.nextTry(now), shop.getTimeZone(), message.getKind()), now);
            if (message.getStatus() == MessageStatus.WAITING) {
                Customer customer = customers.findById(message.getCustomerId()).orElseThrow();
                message.expect(channels.reachOf(customer).expected(message.wasHandedOver()));
            }
        }
    }

    /** Unless somebody has noted something newer. */
    private void takeBack(OutgoingMessage.Announced announced) {
        announcements
                .findAndLock(announced.appointmentId())
                .filter(visit -> Objects.equals(visit.announcedStartsAt(), announced.after()))
                .ifPresent(visit -> announcements.note(visit.id(), announced.before()));
    }

    /** A notice that nobody has sent in time is still news to the customer, so somebody has to call. */
    private static void giveUp(CustomerMessage message) {
        if (message.wasTried() || message.getKind() == MessageKind.APPOINTMENT) {
            message.fail(MessageReason.GAVE_UP);
        } else {
            message.skip(MessageReason.CHANGED);
        }
    }
}
