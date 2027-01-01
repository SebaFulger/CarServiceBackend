package com.carservice.message;

import com.carservice.appointment.Announcements;
import com.carservice.appointment.AppointmentStatus;
import com.carservice.appointment.NoticeKind;
import com.carservice.appointment.ShopSettings;
import com.carservice.appointment.ShopSettingsRepository;
import com.carservice.customer.ContactChannel;
import com.carservice.shop.Shop;
import com.carservice.shop.ShopRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes down what the customers of a shop have to be reminded of, and has no row yet (ADR 0023). It can run at any time and
 * any number of times. Whether it still holds is looked at again when it leaves, see {@link MessageOutbox}.
 */
@Service
class MessagePlanner {

    private static final Limit MOST_VISITS = Limit.of(2_000);

    /** Far more than one evening brings. Beyond it, the next change of an appointment announces it again. */
    private static final Limit MOST_RESTORED = Limit.of(5_000);

    private final DueItems items;
    private final DueRepository due;
    private final Channels channels;
    private final Barriers barriers;
    private final CustomerMessageRepository messages;
    private final PastMessages pastMessages;
    private final Announcements announcements;
    private final ShopSettingsRepository settings;
    private final ShopRepository shops;
    private final WhatToTell whatToTell;
    private final Clock clock;

    MessagePlanner(
            DueItems items,
            DueRepository due,
            Channels channels,
            Barriers barriers,
            CustomerMessageRepository messages,
            PastMessages pastMessages,
            Announcements announcements,
            ShopSettingsRepository settings,
            ShopRepository shops,
            WhatToTell whatToTell,
            Clock clock) {
        this.items = items;
        this.due = due;
        this.channels = channels;
        this.barriers = barriers;
        this.messages = messages;
        this.pastMessages = pastMessages;
        this.announcements = announcements;
        this.settings = settings;
        this.shops = shops;
        this.whatToTell = whatToTell;
        this.clock = clock;
    }

    /** The caller has opened the scope of the shop. Nothing happens while another instance plans for it. */
    @Transactional
    void plan(UUID shopId) {
        ShopSettings chosen = settings.findAndLockIfFree().orElse(null);
        Shop shop = shops.findById(shopId).filter(Shop::isActive).orElse(null);
        if (chosen == null || shop == null || !barriers.allowMessagesOf(shop) && !chosen.areMessagesHeld()) {
            return;
        }
        Instant now = clock.instant();
        if (chosen.areMessagesHeld()) {
            // Before anything is saved, because a new message holds on to its customer, and an erasure needs both.
            believeRestoredNotices(now);
        }
        List<PlannedMessage> untold = findUntold(chosen, shop, now);
        Map<UUID, Reach> reaches =
                channels.reachOf(untold.stream().map(PlannedMessage::customerId).collect(Collectors.toSet()));
        for (PlannedMessage message : untold) {
            ContactChannel channel = reaches.get(message.customerId()).expected(false);
            messages.save(
                    chosen.areMessagesHeld()
                            ? CustomerMessage.heldBack(message, channel, now)
                            : CustomerMessage.waiting(message, channel, now));
        }
        if (chosen.areMessagesHeld()) {
            settings.releaseMessages();
        }
    }

    /** They may have left after the backup. Otherwise the next small change of the appointment would announce it again. */
    private void believeRestoredNotices(Instant now) {
        for (UUID appointment : messages.findAppointmentsOfRestoredNotices(MOST_RESTORED)) {
            announcements
                    .findAndLock(appointment)
                    .filter(visit -> visit.status() == AppointmentStatus.CONFIRMED
                            && visit.startsAt().isAfter(now))
                    .ifPresent(visit -> announcements.note(visit.id(), visit.startsAt()));
        }
    }

    /**
     * After a restore everything that is due, whatever the settings and the consents say: both may have been given after the
     * backup, and will be given again. Then nothing may leave a second time.
     */
    private List<PlannedMessage> findUntold(ShopSettings chosen, Shop shop, Instant now) {
        LocalDate today = LocalDate.ofInstant(now, shop.getTimeZone());
        boolean onlyReachable = !chosen.areMessagesHeld();
        List<DueItem> found = new ArrayList<>();
        List<ComingVisit> visits = new ArrayList<>();
        for (NoticeKind kind : NoticeKind.values()) {
            if (!chosen.areMessagesHeld() && !chosen.tellsAbout(kind)) {
                continue;
            }
            if (kind == NoticeKind.APPOINTMENT) {
                visits.addAll(due.findVisits(
                        now, WhatToTell.remindedUntil(now, shop), onlyReachable, channels.haveSms(), MOST_VISITS));
            } else {
                MessageKind reminder = MessageKind.about(kind);
                found.addAll(items.findToTell(
                        kind, ReminderWindow.from(reminder, today), ReminderWindow.to(reminder, today), onlyReachable));
            }
        }
        return Stream.concat(planDue(found, shop, now), planVisits(visits, shop, now))
                .toList();
    }

    private Stream<PlannedMessage> planDue(List<DueItem> found, Shop shop, Instant now) {
        if (found.isEmpty()) {
            return Stream.empty();
        }
        TellingHistory history = pastMessages.before(found, null);
        return found.stream().flatMap(item -> whatToTell.remindOf(item, history, shop, now).stream());
    }

    private Stream<PlannedMessage> planVisits(List<ComingVisit> visits, Shop shop, Instant now) {
        if (visits.isEmpty()) {
            return Stream.empty();
        }
        LocalDate yesterday = LocalDate.ofInstant(now, shop.getTimeZone()).minusDays(1);
        List<VisitMessage> told = messages.findAboutVisits(
                visits.stream().map(ComingVisit::appointmentId).toList(), startOf(yesterday, shop));
        // Also one that was skipped has used up its occasion.
        return visits.stream()
                .flatMap(visit -> whatToTell.remindOf(visit, told, shop, now).stream())
                .filter(message -> !messages.exists(
                        message.customerId(),
                        message.vehicleId(),
                        message.kind(),
                        message.subjectId(),
                        message.occasion()));
    }

    private static Instant startOf(LocalDate day, Shop shop) {
        return day.atStartOfDay(shop.getTimeZone()).toInstant();
    }
}
