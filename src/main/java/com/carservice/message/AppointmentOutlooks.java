package com.carservice.message;

import com.carservice.appointment.AnnouncedVisit;
import com.carservice.appointment.Announcements;
import com.carservice.appointment.AppointmentStatus;
import com.carservice.appointment.MessageBarrier;
import com.carservice.appointment.NoticeKind;
import com.carservice.appointment.ShopSettings;
import com.carservice.appointment.ShopSettingsRepository;
import com.carservice.common.error.ApiException;
import com.carservice.common.error.ErrorCode;
import com.carservice.customer.CustomerRepository;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import com.carservice.tenancy.SignedInUser;
import com.carservice.vehicle.VehicleRepository;
import com.carservice.vehicle.VehicleSummary;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Says what the customer of an appointment knows and will hear, and what confirming or cancelling it would bring. It has no
 * rules of its own about messages: what is told and when comes from {@link WhatToTell}, which way from {@link Reach}, and how
 * many from {@link MessageLimits}, all of which decide as well when a message is written and when it leaves (ADR 0023).
 */
@Service
class AppointmentOutlooks {

    /** Nobody gives one appointment to more people. */
    private static final Limit MOST_FORMER_CUSTOMERS = Limit.of(20);

    /**
     * A message that would leave, if nothing stops it.
     *
     * @param triedBefore whether a provider has refused it for now
     */
    private record Coming(AnnouncementOutlook.News news, AppointmentNews content, Instant at, boolean triedBefore) {}

    /**
     * What is the same for the appointment as it is and as it could be.
     *
     * @param held after a restore, until the next planning
     * @param barrier what keeps every message from the customer, or null
     * @param reach null if there is no customer
     * @param waiting the notice that is there already, or null
     * @param room what the shop may still send
     * @param lastLeft the last message about it that this customer has got, or may have, or null
     */
    private record Situation(
            Shop shop,
            Instant now,
            boolean held,
            @Nullable MessageBarrier barrier,
            @Nullable Reach reach,
            @Nullable String licensePlate,
            RoomLeft room,
            @Nullable CustomerMessage waiting,
            @Nullable CustomerMessage lastLeft) {}

    private final Announcements announcements;
    private final CustomerMessageRepository messages;
    private final CustomerRepository customers;
    private final VehicleRepository vehicles;
    private final ShopSettingsRepository settings;
    private final ShopRepository shops;
    private final Channels channels;
    private final Barriers barriers;
    private final WhatToTell whatToTell;
    private final MessageLimits limits;
    private final MessageWriter writer;
    private final Clock clock;

    AppointmentOutlooks(
            Announcements announcements,
            CustomerMessageRepository messages,
            CustomerRepository customers,
            VehicleRepository vehicles,
            ShopSettingsRepository settings,
            ShopRepository shops,
            Channels channels,
            Barriers barriers,
            WhatToTell whatToTell,
            MessageLimits limits,
            MessageWriter writer,
            Clock clock) {
        this.announcements = announcements;
        this.messages = messages;
        this.customers = customers;
        this.vehicles = vehicles;
        this.settings = settings;
        this.shops = shops;
        this.channels = channels;
        this.barriers = barriers;
        this.whatToTell = whatToTell;
        this.limits = limits;
        this.writer = writer;
        this.clock = clock;
    }

    /** With one view of the database, or a message could leave while it is put together. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    AppointmentOutlookResponse of(SignedInUser me, UUID appointmentId, SmsRoom smsOfAll) {
        AnnouncedVisit visit =
                announcements.find(appointmentId).orElseThrow(() -> new ApiException(ErrorCode.APPOINTMENT_NOT_FOUND));
        Shop shop = shops.findById(me.shopId()).orElseThrow();
        Situation situation = situationOf(visit, shop, smsOfAll, clock.instant());
        boolean ahead = visit.startsAt().isAfter(situation.now());
        boolean requested = visit.status() == AppointmentStatus.REQUESTED;
        boolean open = requested || visit.status() == AppointmentStatus.CONFIRMED;
        return new AppointmentOutlookResponse(
                Optional.ofNullable(visit.announcedStartsAt())
                        .map(at -> AppointmentOutlookResponse.AnnouncedTime.of(at, shop.getTimeZone()))
                        .orElse(null),
                outlookOf(visit, true, situation),
                messages.findFormerCustomers(
                        appointmentId,
                        visit.customerId(),
                        LocalDate.ofInstant(situation.now(), shop.getTimeZone()),
                        CustomerMessage.CANCELLED,
                        MOST_FORMER_CUSTOMERS),
                ahead && requested ? outlookOf(as(AppointmentStatus.CONFIRMED, visit), false, situation) : null,
                ahead && open ? outlookOf(as(AppointmentStatus.CANCELLED, visit), false, situation) : null);
    }

    private Situation situationOf(AnnouncedVisit visit, Shop shop, SmsRoom smsOfAll, Instant now) {
        var customer = Optional.ofNullable(visit.customerId())
                .flatMap(customers::findById)
                .orElse(null);
        Reach reach = customer == null ? null : channels.reachOf(customer);
        ShopSettings chosen = settings.find().orElse(null);
        return new Situation(
                shop,
                now,
                chosen != null && chosen.areMessagesHeld(),
                barriers.wayOf(shop, chosen, reach, NoticeKind.APPOINTMENT).barrier(),
                reach,
                Optional.ofNullable(visit.vehicleId())
                        .flatMap(vehicles::findById)
                        .map(vehicle -> VehicleSummary.from(vehicle).licensePlate())
                        .orElse(null),
                limits.roomOf(shop, smsOfAll, now),
                messages.findWaitingNotice(visit.id()).orElse(null),
                customer == null
                        ? null
                        : messages.findLeft(visit.id(), customer.getId(), Limit.of(1)).stream()
                                .findFirst()
                                .orElse(null));
    }

    /** @param saved whether it is like this already, so that no notice is written any more */
    private AnnouncementOutlook outlookOf(AnnouncedVisit visit, boolean saved, Situation situation) {
        if (!matters(visit, situation.now())) {
            return AnnouncementOutlook.NOTHING;
        }
        boolean knows = knows(visit, situation.lastLeft());
        if (situation.barrier() != null && !knows) {
            return AnnouncementOutlook.barred(situation.barrier());
        }
        List<Coming> coming = situation.barrier() == null ? comingOf(visit, saved, situation) : List.of();
        AnnouncementOutlook.Message message = coming.stream()
                .flatMap(next -> messageOf(next, situation).stream())
                .findFirst()
                .orElse(null);
        return new AnnouncementOutlook(
                message,
                knows
                        ? doubtAbout(situation.lastLeft())
                        : whyCall(visit, saved, message, !coming.isEmpty(), situation.now()));
    }

    /** One that is over, that nobody has promised, or whose car is here already, leaves nothing to tell. */
    private static boolean matters(AnnouncedVisit visit, Instant now) {
        boolean told = visit.status() == AppointmentStatus.CONFIRMED || visit.status() == AppointmentStatus.CANCELLED;
        boolean expected =
                visit.announcedStartsAt() != null && visit.announcedStartsAt().isAfter(now);
        return told && (visit.startsAt().isAfter(now) || expected);
    }

    private static boolean knows(AnnouncedVisit visit, @Nullable CustomerMessage lastLeft) {
        if (visit.status() == AppointmentStatus.CANCELLED) {
            return visit.announcedStartsAt() == null && lastLeft != null && lastLeft.saysCancelled();
        }
        return visit.startsAt().equals(visit.announcedStartsAt());
    }

    private static @Nullable MessageBarrier doubtAbout(@Nullable CustomerMessage lastLeft) {
        return lastLeft != null && lastLeft.getStatus() == MessageStatus.UNKNOWN ? MessageBarrier.NO_ANSWER : null;
    }

    private static @Nullable MessageBarrier whyCall(
            AnnouncedVisit visit,
            boolean saved,
            AnnouncementOutlook.@Nullable Message message,
            boolean limited,
            Instant now) {
        Instant countsOn = visit.announcedStartsAt();
        if (message != null) {
            return countsOn != null && !message.at().isBefore(countsOn) ? MessageBarrier.TOO_LATE : null;
        }
        if (limited) {
            return MessageBarrier.LIMIT;
        }
        boolean tooLate = !saved && AppointmentNews.of(visit, now).isPresent();
        return tooLate ? MessageBarrier.TOO_LATE : MessageBarrier.NOT_TOLD;
    }

    /** The notice first, and if that has no room the reminder. */
    private List<Coming> comingOf(AnnouncedVisit visit, boolean saved, Situation situation) {
        CustomerMessage waiting = situation.waiting();
        Optional<Coming> notice = whatToTell
                .noticeOf(visit, waiting, situation.shop(), situation.now())
                .filter(found -> found.waits() || !saved)
                .map(found -> new Coming(
                        newsOf(found.news()),
                        found.news(),
                        found.message().dueAt(),
                        found.waits() && waiting.wasHandedOver()));
        return Stream.concat(notice.stream(), reminderOf(visit, situation).stream())
                .toList();
    }

    private static AnnouncementOutlook.News newsOf(AppointmentNews news) {
        return switch (news.text()) {
            case APPOINTMENT_CANCELLED -> AnnouncementOutlook.News.CANCELLED;
            case APPOINTMENT_MOVED -> AnnouncementOutlook.News.MOVED;
            default -> AnnouncementOutlook.News.CONFIRMED;
        };
    }

    /** The one that waits, or the one that will be planned. One that was skipped does not come again. */
    private Optional<Coming> reminderOf(AnnouncedVisit visit, Situation situation) {
        if (visit.status() != AppointmentStatus.CONFIRMED) {
            return Optional.empty();
        }
        Shop shop = situation.shop();
        ZoneId zone = shop.getTimeZone();
        CustomerMessage known = messages.findReminder(
                        visit.customerId(),
                        visit.vehicleId(),
                        visit.id(),
                        visit.startsAt().toString())
                .orElse(null);
        if (known != null && known.getStatus() != MessageStatus.WAITING) {
            return Optional.empty();
        }
        Instant from = known == null ? WhatToTell.remindedFrom(visit.startsAt(), shop) : known.getDueAt();
        if (situation.held() && !from.isAfter(situation.now())) {
            // The planning will note it, and send it to nobody.
            return Optional.empty();
        }
        List<VisitMessage> told = messages.findAboutVisits(List.of(visit.id()), Instant.EPOCH).stream()
                .filter(message -> known == null || !message.id().equals(known.getId()))
                .toList();
        var coming = new ComingVisit(visit.id(), visit.vehicleId(), visit.customerId(), visit.startsAt());
        return whatToTell
                .remindOf(coming, told, shop, from.isBefore(situation.now()) ? situation.now() : from)
                .filter(planned -> known == null || !known.isExpired(planned.dueAt()))
                .map(planned -> new Coming(
                        AnnouncementOutlook.News.REMINDER,
                        AppointmentNews.reminder(visit.startsAt(), LocalDate.ofInstant(planned.dueAt(), zone), zone),
                        planned.dueAt(),
                        known != null && known.wasHandedOver()));
    }

    /** Empty if there is no room for it. What is sent until another day, or another month, nobody knows. */
    private Optional<AnnouncementOutlook.Message> messageOf(Coming coming, Situation situation) {
        Reach reach = situation.reach();
        Way way = reach.choose(
                coming.triedBefore(), () -> situation.room().fits(asSms(coming.content(), situation), coming.at()));
        boolean full =
                situation.room().findReached(reach.addresses(), coming.at()).isPresent();
        return way.isOpen() && !full
                ? Optional.of(new AnnouncementOutlook.Message(coming.news(), way.channel(), coming.at()))
                : Optional.empty();
    }

    private Sms asSms(AppointmentNews news, Situation situation) {
        Shop shop = situation.shop();
        Sentence sentence = writer.tellOf(news.text(), news.startsAt(), situation.licensePlate(), shop);
        return writer.asSms(sentence, situation.reach().mobile(), writer.linkWith(LinkToken.next()), shop);
    }

    private static AnnouncedVisit as(AppointmentStatus status, AnnouncedVisit visit) {
        return new AnnouncedVisit(
                visit.id(), status, visit.vehicleId(), visit.customerId(), visit.startsAt(), visit.announcedStartsAt());
    }
}
