package com.carservice.message;

import com.carservice.appointment.AnnouncedVisit;
import com.carservice.appointment.Announcements;
import com.carservice.appointment.AppointmentStatus;
import com.carservice.appointment.MessageBarrier;
import com.carservice.appointment.ShopSettings;
import com.carservice.appointment.ShopSettingsRepository;
import com.carservice.common.Delivery;
import com.carservice.customer.ContactChannel;
import com.carservice.customer.Customer;
import com.carservice.customer.CustomerRepository;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import com.carservice.vehicle.Vehicle;
import com.carservice.vehicle.VehicleRepository;
import com.carservice.vehicle.VehicleSummary;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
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
    private final Barriers barriers;
    private final VehicleRepository vehicles;
    private final MessageWriter writer;
    private final WhatToTell whatToTell;
    private final SendingHours hours;
    private final MessageLimits limits;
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
            Barriers barriers,
            VehicleRepository vehicles,
            MessageWriter writer,
            WhatToTell whatToTell,
            SendingHours hours,
            MessageLimits limits,
            Clock clock) {
        this.messages = messages;
        this.items = items;
        this.pastMessages = pastMessages;
        this.announcements = announcements;
        this.settings = settings;
        this.shops = shops;
        this.customers = customers;
        this.channels = channels;
        this.barriers = barriers;
        this.vehicles = vehicles;
        this.writer = writer;
        this.whatToTell = whatToTell;
        this.hours = hours;
        this.limits = limits;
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
        if (!shop.isActive()) {
            message.skip(MessageReason.NOT_ALLOWED);
            return Optional.empty();
        }
        if (chosen != null && chosen.areMessagesHeld()) {
            // The planning has to note first what may have been sent before the restore.
            return Optional.empty();
        }
        Reach reach =
                channels.reachOf(customers.findById(message.getCustomerId()).orElseThrow());
        MessageBarrier barrier =
                barriers.find(shop, chosen, reach, message.getKind().setting());
        if (barrier == MessageBarrier.PAUSED) {
            // Somebody has switched it off after this run began. It leaves once it is on again.
            return Optional.empty();
        }
        if (barrier != null) {
            message.skip(reasonOf(barrier));
            return Optional.empty();
        }
        return take(message, reach, visit, shop, now, run);
    }

    private static MessageReason reasonOf(MessageBarrier barrier) {
        return switch (barrier) {
            // Nothing is wrong with the customer, who does not know, so somebody has to call.
            case BLOCKED_BY_PLATFORM, PREMIUM_NUMBER, PAUSED, SMS_OFF -> MessageReason.NOT_ALLOWED;
            case STOPPED, NO_CONSENT -> MessageReason.STOPPED;
            case ADDRESS_REFUSED, NO_MOBILE_NUMBER -> MessageReason.ADDRESS_REFUSED;
            case LIMIT -> MessageReason.SHOP_LIMIT;
            case NO_CUSTOMER, ARCHIVED, SWITCHED_OFF, NO_ADDRESS, TOO_LATE, NOT_TOLD, NO_ANSWER ->
                MessageReason.CHANGED;
        };
    }

    private Optional<OutgoingMessage> take(
            CustomerMessage message,
            Reach reach,
            @Nullable AnnouncedVisit visit,
            Shop shop,
            Instant now,
            SendingRun run) {
        if (reach.refusal() != null) {
            message.skip(reasonOf(reach.refusal()));
            return Optional.empty();
        }
        Content content = contentOf(message, visit, shop, now).orElse(null);
        if (content == null) {
            message.skip(MessageReason.CHANGED);
            return Optional.empty();
        }
        String token = LinkToken.next();
        String link = writer.linkWith(token);
        Supplier<Sms> sms = () -> writer.asSms(content.sentence(), reach.mobile(), link, shop);
        RoomLeft room = limits.roomOf(shop, run.sms(), now);
        Way way = reach.choose(message.wasHandedOver(), () -> room.fits(sms.get(), now));
        MessageReason obstacle = way.isOpen() ? null : reasonOf(way.barrier());
        if (obstacle == MessageReason.ADDRESS_REFUSED) {
            message.refuse(way.channel(), reach.typed(way.channel()));
            return Optional.empty();
        }
        MessageReason tooMany = room.findReached(reach.addresses(), now).orElse(null);
        if (tooMany != null) {
            skipOrWaitForTomorrow(message, tooMany, room, now);
            return Optional.empty();
        }
        Instant later = way.barrier() == MessageBarrier.LIMIT
                ? room.waitsUntil(sms.get(), message.getKind(), now).orElse(null)
                : null;
        if (later != null) {
            waitForRoom(message, later, now);
            return Optional.empty();
        }
        if (obstacle != null) {
            message.skip(obstacle);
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

    /**
     * Others have used up the SMS of the day, and the shop can do nothing about it. All that the shop has of the same kind goes
     * along at once, as below.
     */
    private void waitForRoom(CustomerMessage message, Instant next, Instant now) {
        if (message.isExpired(next)) {
            message.skip(MessageReason.SHOP_LIMIT);
        } else {
            message.startAgainAt(next);
        }
        messages.moveSmsReminders(now, next);
        messages.skipSmsReminders(now, next);
    }

    /**
     * What the shop has no room for today may still help tomorrow. Then all that it has waiting goes there at once, or it would
     * take one after the other and hold up the others. Not an appointment: about that somebody has to call now. An address that
     * has had enough for a day gets no more of the same.
     */
    private void skipOrWaitForTomorrow(CustomerMessage message, MessageReason tooMany, RoomLeft room, Instant now) {
        if (tooMany != MessageReason.SHOP_LIMIT || message.getKind().isAboutAppointment()) {
            message.skip(tooMany);
            return;
        }
        Instant next = room.tomorrow(message.getKind());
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
        return Optional.of(AppointmentNews.reminder(visit.startsAt(), today, shop.getTimeZone()));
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
