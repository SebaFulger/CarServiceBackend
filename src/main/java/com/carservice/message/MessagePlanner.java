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
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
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

    private static final Duration BETWEEN_TWO_ABOUT_ONE_WORK = Duration.ofDays(60);
    private static final Limit MOST_VISITS = Limit.of(2_000);

    private final DueItems items;
    private final DueRepository due;
    private final CustomerMessageRepository messages;
    private final Announcements announcements;
    private final ShopSettingsRepository settings;
    private final ShopRepository shops;
    private final SendingHours hours;
    private final Clock clock;

    MessagePlanner(
            DueItems items,
            DueRepository due,
            CustomerMessageRepository messages,
            Announcements announcements,
            ShopSettingsRepository settings,
            ShopRepository shops,
            SendingHours hours,
            Clock clock) {
        this.items = items;
        this.due = due;
        this.messages = messages;
        this.announcements = announcements;
        this.settings = settings;
        this.shops = shops;
        this.hours = hours;
        this.clock = clock;
    }

    /** The caller has opened the scope of the shop. Nothing happens while another instance plans for it. */
    @Transactional
    void plan(UUID shopId) {
        ShopSettings chosen = settings.findAndLockIfFree().orElse(null);
        Shop shop = shops.findById(shopId).filter(Shop::isActive).orElse(null);
        if (chosen == null || shop == null) {
            return;
        }
        Instant now = clock.instant();
        if (chosen.areMessagesHeld()) {
            // Before anything is saved, because a new message holds on to its customer, and an erasure needs both.
            believeRestoredNotices(now);
        }
        for (PlannedMessage message : findUntold(chosen, shop, now)) {
            messages.save(
                    chosen.areMessagesHeld()
                            ? CustomerMessage.heldBack(message, ContactChannel.EMAIL, now)
                            : CustomerMessage.waiting(message, ContactChannel.EMAIL, now));
        }
        if (chosen.areMessagesHeld()) {
            settings.releaseMessages();
        }
    }

    /** They may have left after the backup. Otherwise the next small change of the appointment would announce it again. */
    private void believeRestoredNotices(Instant now) {
        for (UUID appointment : messages.findAppointmentsOfRestoredNotices()) {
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
                visits.addAll(due.findVisits(now, startOf(today.plusDays(2), shop), onlyReachable, MOST_VISITS));
            } else {
                MessageKind reminder = MessageKind.about(kind);
                found.addAll(items.findToTell(
                        kind, ReminderWindow.from(reminder, today), ReminderWindow.to(reminder, today), onlyReachable));
            }
        }
        // The search above goes back for some months. Work that was done longer ago can have an older message.
        return Stream.concat(planDue(found, shop, now), planVisits(visits, shop, now))
                .filter(message -> !messages.exists(
                        message.customerId(),
                        message.vehicleId(),
                        message.kind(),
                        message.subjectId(),
                        message.occasion()))
                .toList();
    }

    private Stream<PlannedMessage> planDue(List<DueItem> found, Shop shop, Instant now) {
        if (found.isEmpty()) {
            return Stream.empty();
        }
        LocalDate today = LocalDate.ofInstant(now, shop.getTimeZone());
        var history = new TellingHistory(messages.findPast(now.minus(DueVehicles.HISTORY)));
        List<PlannedMessage> planned = new ArrayList<>();
        for (DueItem item : found) {
            ReminderWindow window = ReminderWindow.of(item, today).orElse(null);
            if (window == null
                    || history.has(item.topic(), window.occasion())
                    || history.wasCalledAbout(item.topic())
                    || history.heardOfWorkSince(item.topic(), now.minus(BETWEEN_TWO_ABOUT_ONE_WORK))) {
                continue;
            }
            Instant leaves =
                    hours.firstFrom(now, shop.getTimeZone(), item.topic().kind());
            Instant tooLate = startOf(window.lastDay().plusDays(1), shop);
            if (leaves.isBefore(tooLate)) {
                planned.add(PlannedMessage.about(item.topic(), window.occasion(), item.dueOn(), leaves, tooLate));
            }
        }
        return planned.stream();
    }

    /** Unless their customers have heard of them on the day before, or on the day itself. */
    private Stream<PlannedMessage> planVisits(List<ComingVisit> visits, Shop shop, Instant now) {
        if (visits.isEmpty()) {
            return Stream.empty();
        }
        LocalDate yesterday = LocalDate.ofInstant(now, shop.getTimeZone()).minusDays(1);
        List<VisitMessage> told = messages.findAboutVisits(
                visits.stream().map(ComingVisit::appointmentId).toList(), startOf(yesterday, shop));
        Instant leaves = hours.firstFrom(now, shop.getTimeZone(), MessageKind.APPOINTMENT_REMINDER);
        return visits.stream()
                .filter(visit -> leaves.isBefore(visit.startsAt()))
                .filter(visit -> told.stream()
                        .noneMatch(message -> message.appointmentId().equals(visit.appointmentId())
                                && !message.at().isBefore(dayBefore(visit.startsAt(), shop))))
                .map(visit -> new PlannedMessage(
                        visit.customerId(),
                        visit.vehicleId(),
                        MessageKind.APPOINTMENT_REMINDER,
                        visit.appointmentId(),
                        visit.startsAt().toString(),
                        LocalDate.ofInstant(visit.startsAt(), shop.getTimeZone()),
                        leaves,
                        visit.startsAt()));
    }

    /** When it begins, on the clock of the shop. A customer who has heard of an appointment since needs no reminder. */
    static Instant dayBefore(Instant startsAt, Shop shop) {
        return startOf(LocalDate.ofInstant(startsAt, shop.getTimeZone()).minusDays(1), shop);
    }

    private static Instant startOf(LocalDate day, Shop shop) {
        return day.atStartOfDay(shop.getTimeZone()).toInstant();
    }
}
